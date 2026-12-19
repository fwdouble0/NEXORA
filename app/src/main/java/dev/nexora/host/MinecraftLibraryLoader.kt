
package dev.nexora.host

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.io.RandomAccessFile
import java.lang.reflect.InvocationTargetException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile

object MinecraftLibraryLoader {

    private const val TAG = "NEXORA-LIBS"
    private const val MAIN = "libminecraftpe.so"
    private const val JAVA_LAYER_ONLY = "libconscrypt_jni.so"

    private val loadFirst = listOf(
        "libc++_shared.so",
        "libMallocRedirect.so",
        "libpairipcore.so"
    )

    private val shimmed = setOf(
        "libPlayFabMultiplayer.so"
    )

    private val stubbed = setOf(
        "libMallocRedirect.so"
    )

    @Volatile
    private var loaded = false

    @Synchronized
    fun load(context: Context): String {
        if (loaded) {
            return "MINECRAFT LIBRARIES: ALREADY LOADED"
        }

        val directory = File(
            context.filesDir,
            "nexora/staging/arm64-v8a"
        )

        require(directory.isDirectory) {
            "Staging directory missing: ${directory.absolutePath}"
        }

        val stagedFiles = directory.listFiles()
            ?.filter {
                it.isFile &&
                    it.extension == "so" &&
                    it.length() > 0L
            }
            ?: emptyList()

        val staged = stagedFiles.associateBy { it.name }

        require(MAIN in staged) {
            "Missing staged $MAIN"
        }

        /*
         * Compatibility replacement selection.
         * Search nativeLibraryDir first, then installed APKs.
         */
        val chosen = staged.toMutableMap()
        val replacements = LinkedHashMap<String, String>()

        val replacementNames = shimmed + stubbed

        val nativeDirectory = File(
            context.applicationInfo.nativeLibraryDir
        )

        for (name in replacementNames.sorted()) {

            if (name !in staged) continue

            val replacement = findCompatibilityReplacement(
                context,
                nativeDirectory,
                name
            )

            require(replacement != null) {
                "Required compatibility replacement missing: $name"
            }

            chosen[name] = replacement
            replacements[name] = replacement.absolutePath

            Log.i(
                TAG,
                "COMPAT REPLACEMENT: $name -> ${replacement.absolutePath}"
            )
        }

        /*
         * Parse dependencies from selected libraries.
         */
        val needs = chosen.mapValues { (_, file) ->
            readElfNeeded(file).filter {
                chosen.containsKey(it)
            }
        }

        fun closure(root: String): Set<String> {
            val result = LinkedHashSet<String>()
            val queue = ArrayDeque<String>()

            queue.add(root)

            while (queue.isNotEmpty()) {
                val name = queue.removeFirst()

                if (!result.add(name)) continue

                needs[name].orEmpty().forEach {
                    queue.add(it)
                }
            }

            return result
        }

        val selected = LinkedHashSet<String>()
        selected.addAll(closure(MAIN))

        val skipped = LinkedHashMap<String, String>()

        for (name in chosen.keys.sorted()) {
            if (name in selected) continue

            val dependencies = closure(name)

            if (name == JAVA_LAYER_ONLY) {
                skipped[name] =
                    "Belongs to Java layer; not loaded by native host"
            } else {
                selected.addAll(dependencies)
            }
        }

        val comparator = Comparator<String> { a, b ->
            val ai = loadFirst.indexOf(a).let {
                if (it < 0) Int.MAX_VALUE else it
            }

            val bi = loadFirst.indexOf(b).let {
                if (it < 0) Int.MAX_VALUE else it
            }

            if (ai != bi) ai.compareTo(bi)
            else a.compareTo(b)
        }

        /*
         * Dependency-first topological order.
         */
        val visited = LinkedHashSet<String>()
        val order = ArrayList<String>()

        fun visit(name: String) {
            if (!visited.add(name)) return
            if (name !in selected) return

            needs[name].orEmpty()
                .filter { it in selected }
                .sortedWith(comparator)
                .forEach { visit(it) }

            order.add(name)
        }

        selected
            .filter { it != MAIN }
            .sortedWith(comparator)
            .forEach { visit(it) }

        visit(MAIN)

        require(order.isNotEmpty()) {
            "Native load order is empty"
        }

        val paths = order.map { name ->
            val file = chosen[name]
                ?: error("Selected library disappeared: $name")

            file.absolutePath
        }.toTypedArray()

        val gameLoader = NexoraApplication.gameClassLoader
            ?: error(
                NexoraApplication.classLoaderError
                    ?: "NEXORA game classloader is unavailable"
            )

        val bridgeClass = gameLoader.loadClass(
            NexoraApplication.NATIVE_BRIDGE
        )

        require(bridgeClass.classLoader === gameLoader) {
            "Native loader bridge has the wrong classloader"
        }

        val loadMethod = bridgeClass.getMethod(
            "load",
            Array<String>::class.java,
            String::class.java
        )

        val tracePath = File(
            context.filesDir,
            "nexora/host_trace.txt"
        ).absolutePath

        Log.i(
            TAG,
            "Invoking ${paths.size} libraries through game classloader"
        )

        try {
            loadMethod.invoke(null, paths, tracePath)
        } catch (e: InvocationTargetException) {
            throw (e.targetException ?: e)
        }

        loaded = true

        return buildString {
            appendLine("NEXORA PRE-BOOT LIBRARY LOAD")
            appendLine("STAGED LIBRARIES: ${stagedFiles.size}")
            appendLine("SELECTED LIBRARIES: ${paths.size}")
            appendLine("NATIVE LOADER: GAME CLASSLOADER")
            appendLine("DEPENDENCY SOURCE: SELECTED LIBRARIES")
            appendLine("MINECRAFT CORE: LOAD REQUEST COMPLETED")

            appendLine()
            appendLine("COMPATIBILITY REPLACEMENTS:")

            if (replacements.isEmpty()) {
                appendLine("NONE")
            } else {
                replacements.forEach { (name, path) ->
                    appendLine(name)
                    appendLine("  $path")
                }
            }

            appendLine()
            appendLine("LOAD ORDER:")

            order.forEachIndexed { index, name ->
                appendLine("${index + 1}. $name")
            }

            if (skipped.isNotEmpty()) {
                appendLine()
                appendLine("SKIPPED:")

                skipped.forEach { (name, reason) ->
                    appendLine("$name: $reason")
                }
            }

            if ("libmaesdk.so" in staged) {
                appendLine()
                appendLine(
                    "NOTICE: libmaesdk.so still uses staged implementation."
                )
            }
        }
    }

    /*
     * Find compatibility library in:
     * 1. Android nativeLibraryDir
     * 2. Base APK
     * 3. Installed split APKs
     */
    private fun findCompatibilityReplacement(
        context: Context,
        nativeDirectory: File,
        name: String
    ): File? {

        val direct = File(nativeDirectory, name)

        if (direct.isFile && direct.length() > 0L) {
            return direct
        }

        val abi = Build.SUPPORTED_ABIS.firstOrNull {
            it == "arm64-v8a"
        } ?: return null

        val apkPaths = buildList {
            add(context.applicationInfo.sourceDir)

            context.applicationInfo.splitSourceDirs?.let {
                addAll(it)
            }
        }

        val destinationDirectory = File(
            context.filesDir,
            "nexora/compat/$abi"
        )

        if (
            !destinationDirectory.exists() &&
            !destinationDirectory.mkdirs()
        ) {
            Log.e(
                TAG,
                "Cannot create compatibility directory: " +
                    destinationDirectory.absolutePath
            )
            return null
        }

        val destination = File(destinationDirectory, name)
        val entryName = "lib/$abi/$name"

        for (apkPath in apkPaths) {

            try {
                ZipFile(apkPath).use { zip ->

                    val entry = zip.getEntry(entryName)

                    if (entry != null && entry.size > 0L) {

                        zip.getInputStream(entry).use { input ->
                            destination.outputStream().use { output ->
                                input.copyTo(output)
                            }
                        }

                        if (
                            destination.isFile &&
                            destination.length() > 0L
                        ) {
                            Log.i(
                                TAG,
                                "COMPAT FOUND IN APK: $apkPath"
                            )

                            return destination
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(
                    TAG,
                    "COMPAT APK SEARCH FAILED: $apkPath",
                    e
                )
            }
        }

        Log.e(
            TAG,
            "COMPATIBILITY LIBRARY NOT FOUND: $name"
        )

        return null
    }

    private data class LoadSegment(
        val offset: Long,
        val virtualAddress: Long,
        val fileSize: Long
    )

    private data class DynamicSegment(
        val offset: Long,
        val fileSize: Long
    )

    private fun readElfNeeded(file: File): List<String> {
        RandomAccessFile(file, "r").use { raf ->

            val ident = readAt(raf, 0, 16)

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

            val header = ByteBuffer.wrap(
                readAt(raf, 0, 64)
            ).order(ByteOrder.LITTLE_ENDIAN)

            val programOffset = header.getLong(32)
            val entrySize =
                header.getShort(54).toInt() and 0xffff
            val entryCount =
                header.getShort(56).toInt() and 0xffff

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

                if (type == 1) {
                    loads.add(
                        LoadSegment(
                            offset,
                            vaddr,
                            fileSize
                        )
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
                if (tag == 1L) neededOffsets.add(value)
                if (tag == 5L) stringTableAddress = value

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
                    it.virtualAddress + it.fileSize
            } ?: error(
                "ELF string table not mapped in ${file.name}"
            )

            val stringTableOffset =
                stringSegment.offset +
                    (stringTableAddress - stringSegment.virtualAddress)

            return neededOffsets.map {
                readCString(raf, stringTableOffset + it)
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

        require(
            offset >= 0L &&
                offset < raf.length()
        ) {
            "ELF string offset out of bounds"
        }

        raf.seek(offset)

        val bytes = ArrayList<Byte>()

        while (bytes.size < 256) {
            val value = raf.read()

            if (value <= 0) break

            bytes.add(value.toByte())
        }

        return bytes.toByteArray().toString(Charsets.UTF_8)
    }
}
