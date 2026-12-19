
package dev.nexora.host

import android.content.res.AssetManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import com.mojang.minecraftpe.MainActivity
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Real in-process Minecraft Activity.
 * Loaded through NexoraGameClassLoader.
 */
class HostedMinecraftActivity : MainActivity() {

    private var mergedAssets: AssetManager? = null

    /**
     * Make native GameActivity use the prepared Minecraft classloader.
     */
    override fun getClassLoader(): ClassLoader {
        return NexoraApplication.gameClassLoader
            ?: super.getClassLoader()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        try {
            val loadReport = loadMinecraftLibraries()
            Log.i(TAG, loadReport)
            forceWebview = true
        } catch (t: Throwable) {
            Log.e(TAG, "Minecraft native dependency loading failed", t)
            throw RuntimeException(
                "NEXORA could not load Minecraft native dependencies: ${t.message}",
                t
            )
        }

        super.onCreate(savedInstanceState)
        applySavedDisplayMode()
    }

    /**
     * Merge Minecraft APK/split APK assets with NEXORA assets.
     * Uses PackageManager instead of creating a foreign package Context.
     */
    override fun getAssets(): AssetManager {
        mergedAssets?.let { return it }

        try {
            val manager =
                AssetManager::class.java.getDeclaredConstructor().newInstance()

            val addAssetPath = AssetManager::class.java.getMethod(
                "addAssetPath",
                String::class.java
            )

            val gameInfo = packageManager.getApplicationInfo(
                NexoraApplication.MC_PACKAGE,
                0
            )

            fun addPath(path: String) {
                val cookie = addAssetPath.invoke(manager, path) as Int
                check(cookie != 0) {
                    "AssetManager rejected APK path: $path"
                }
            }

            // Minecraft base APK.
            addPath(gameInfo.sourceDir)

            // Minecraft split APKs.
            gameInfo.splitSourceDirs?.forEach { path ->
                addPath(path)
            }

            // NEXORA base APK and splits.
            addPath(applicationInfo.sourceDir)

            applicationInfo.splitSourceDirs?.forEach { path ->
                addPath(path)
            }

            mergedAssets = manager
            return manager

        } catch (t: Throwable) {
            Log.e(TAG, "Merged Minecraft AssetManager creation failed", t)
            throw IllegalStateException(
                "Cannot create Minecraft AssetManager",
                t
            )
        }
    }

    /**
     * Load staged Minecraft native libraries in dependency order.
     */
    private fun loadMinecraftLibraries(): String {
        val directory = File(
            filesDir,
            "nexora/staging/arm64-v8a"
        )

        val files = directory.listFiles()
            ?.filter {
                it.isFile &&
                    it.extension == "so" &&
                    it.length() > 0L
            }
            ?: emptyList()

        val byName = files.associateBy { it.name }

        val main = "libminecraftpe.so"

        require(byName.containsKey(main)) {
            "Missing staged $main"
        }

        val dependencies = byName.mapValues { (_, file) ->
            readElfNeeded(file)
        }

        val selected = LinkedHashSet<String>()

        fun collect(name: String) {
            if (!selected.add(name)) return

            dependencies[name]
                .orEmpty()
                .filter {
                    byName.containsKey(it) &&
                        it != "libconscrypt_jni.so"
                }
                .forEach {
                    collect(it)
                }
        }

        collect(main)

        val loadFirst = listOf(
            "libc++_shared.so",
            "libMallocRedirect.so",
            "libpairipcore.so"
        )

        val comparator = compareBy<String> {
            val index = loadFirst.indexOf(it)
            if (index < 0) Int.MAX_VALUE else index
        }.thenBy { it }

        val visited = HashSet<String>()
        val order = ArrayList<String>()

        fun visit(name: String) {
            if (!selected.contains(name) || !visited.add(name)) {
                return
            }

            dependencies[name]
                .orEmpty()
                .filter { selected.contains(it) }
                .sortedWith(comparator)
                .forEach {
                    visit(it)
                }

            order += name
        }

        selected
            .filter { it != main }
            .sortedWith(comparator)
            .forEach {
                visit(it)
            }

        visit(main)

        val loaded = ArrayList<String>()

        for (name in order) {
            val file = byName[name] ?: continue

            System.load(file.absolutePath)

            loaded += name
            Log.i(TAG, "Loaded ${file.name}")
        }

        require(loaded.contains(main)) {
            "Minecraft core was not loaded"
        }

        return buildString {
            appendLine("NEXORA IN-PROCESS HOST")
            appendLine("CLASSLOADER: ${javaClass.classLoader}")
            appendLine("MINECRAFT LIBRARIES LOADED: ${loaded.size}")

            loaded.forEach {
                appendLine("  $it")
            }

            appendLine("CORE: LOADED")
        }
    }

    private data class LoadSegment(
        val offset: Long,
        val virtualAddress: Long,
        val memorySize: Long
    )

    private data class DynamicSegment(
        val offset: Long,
        val fileSize: Long
    )

    /**
     * Read DT_NEEDED entries from an ELF64 little-endian library.
     */
    private fun readElfNeeded(file: File): List<String> {
        RandomAccessFile(file, "r").use { raf ->

            val ident = ByteArray(16)

            raf.seek(0)
            raf.readFully(ident)

            require(
                ident[0] == 0x7f.toByte() &&
                    ident[1] == 'E'.code.toByte() &&
                    ident[2] == 'L'.code.toByte() &&
                    ident[3] == 'F'.code.toByte()
            ) {
                "${file.name} is not ELF"
            }

            require(
                ident[4].toInt() == 2 &&
                    ident[5].toInt() == 1
            ) {
                "${file.name} is not ELF64 little-endian"
            }

            val header = readAt(raf, 0, 64)

            val h = ByteBuffer.wrap(header)
                .order(ByteOrder.LITTLE_ENDIAN)

            val programOffset = h.getLong(32)
            val entrySize = h.getShort(54).toInt() and 0xffff
            val entryCount = h.getShort(56).toInt() and 0xffff

            require(
                entrySize >= 56 &&
                    entryCount in 1..4096
            ) {
                "Invalid ELF program headers: ${file.name}"
            }

            val loads = ArrayList<LoadSegment>()
            var dynamic: DynamicSegment? = null

            for (i in 0 until entryCount) {
                val bytes = readAt(
                    raf,
                    programOffset + i.toLong() * entrySize,
                    entrySize
                )

                val p = ByteBuffer.wrap(bytes)
                    .order(ByteOrder.LITTLE_ENDIAN)

                val type = p.getInt(0)
                val offset = p.getLong(8)
                val vaddr = p.getLong(16)
                val fileSize = p.getLong(32)
                val memorySize = p.getLong(40)

                if (type == 1) {
                    loads += LoadSegment(
                        offset,
                        vaddr,
                        memorySize
                    )
                }

                if (type == 2) {
                    dynamic = DynamicSegment(
                        offset,
                        fileSize
                    )
                }
            }

            val dyn = dynamic ?: return emptyList()

            val neededOffsets = ArrayList<Long>()
            var stringTableAddress = -1L

            var position = dyn.offset
            val end = dyn.offset + dyn.fileSize

            while (position + 16 <= end) {
                val entry = ByteBuffer.wrap(
                    readAt(raf, position, 16)
                ).order(ByteOrder.LITTLE_ENDIAN)

                val tag = entry.getLong(0)
                val value = entry.getLong(8)

                if (tag == 0L) break

                if (tag == 1L) {
                    neededOffsets += value
                }

                if (tag == 5L) {
                    stringTableAddress = value
                }

                position += 16
            }

            if (
                neededOffsets.isEmpty() ||
                stringTableAddress < 0L
            ) {
                return emptyList()
            }

            val stringSegment = loads.firstOrNull {
                stringTableAddress >= it.virtualAddress &&
                    stringTableAddress <
                    it.virtualAddress + it.memorySize
            } ?: throw IllegalStateException(
                "ELF string table not mapped in ${file.name}"
            )

            val stringTableOffset =
                stringSegment.offset +
                    (stringTableAddress - stringSegment.virtualAddress)

            return neededOffsets.map { offset ->
                readCString(
                    raf,
                    stringTableOffset + offset
                )
            }
        }
    }

    private fun readAt(
        raf: RandomAccessFile,
        offset: Long,
        length: Int
    ): ByteArray {
        require(
            offset >= 0L &&
                length >= 0 &&
                offset + length <= raf.length()
        ) {
            "ELF read out of bounds"
        }

        val bytes = ByteArray(length)

        raf.seek(offset)
        raf.readFully(bytes)

        return bytes
    }

    private fun readCString(
        raf: RandomAccessFile,
        offset: Long
    ): String {
        raf.seek(offset)

        val bytes = ArrayList<Byte>()

        while (bytes.size < 512) {
            val value = raf.read()

            if (value <= 0) break

            bytes += value.toByte()
        }

        return bytes.toByteArray().toString(Charsets.UTF_8)
    }

    private fun applySavedDisplayMode() {
        val mode = getSharedPreferences(
            "nexora_frame_pacing",
            MODE_PRIVATE
        ).getString(
            "display_mode",
            "SYSTEM"
        ) ?: "SYSTEM"

        if (mode != "HIGHEST") return

        val display =
            if (Build.VERSION.SDK_INT >= 30) {
                display
            } else {
                windowManager.defaultDisplay
            }

        if (display == null) return

        val current = display.mode

        val fastest = display.supportedModes
            .filter {
                it.physicalWidth == current.physicalWidth &&
                    it.physicalHeight == current.physicalHeight
            }
            .maxByOrNull {
                it.refreshRate
            } ?: current

        val attributes = window.attributes

        attributes.preferredDisplayModeId = fastest.modeId

        window.attributes = attributes
    }

    companion object {
        private const val TAG = "NEXORA-HOST"
    }
}
