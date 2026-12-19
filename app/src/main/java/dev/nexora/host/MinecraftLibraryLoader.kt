package dev.nexora.host

import android.content.Context
import android.util.Log
import java.io.File
import java.io.RandomAccessFile
import java.lang.reflect.InvocationTargetException
import java.nio.ByteBuffer
import java.nio.ByteOrder

object MinecraftLibraryLoader {

    private const val TAG = "NEXORA-LIBS"
    private const val MAIN = "libminecraftpe.so"
    private const val JAVA_LAYER_ONLY = "libconscrypt_jni.so"

    private val loadFirst = listOf(
        "libc++_shared.so",
        "libMallocRedirect.so",
        "libpairipcore.so"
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

        val files = directory.listFiles()
            ?.filter {
                it.isFile &&
                    it.extension == "so" &&
                    it.length() > 0L
            }
            ?: emptyList()

        val byName = files.associateBy { it.name }

        require(MAIN in byName) {
            "Missing staged $MAIN"
        }

        val needs = byName.mapValues { (_, file) ->
            readElfNeeded(file).filter {
                byName.containsKey(it)
            }
        }

        fun closure(root: String): Set<String> {
            val result = LinkedHashSet<String>()
            val queue = ArrayDeque<String>()

            queue.add(root)

            while (queue.isNotEmpty()) {
                val name = queue.removeFirst()

                if (!result.add(name)) {
                    continue
                }

                needs[name].orEmpty().forEach {
                    queue.add(it)
                }
            }

            return result
        }

        val selected = LinkedHashSet<String>()
        selected.addAll(closure(MAIN))

        val skipped = ArrayList<String>()

        for (name in byName.keys.sorted()) {
            if (name in selected) {
                continue
            }

            if (name == JAVA_LAYER_ONLY) {
                skipped += "$name (Java-layer library)"
                continue
            }

            selected.addAll(closure(name))
        }

        val comparator = Comparator<String> { a, b ->
            val ai = loadFirst.indexOf(a).let {
                if (it < 0) Int.MAX_VALUE else it
            }

            val bi = loadFirst.indexOf(b).let {
                if (it < 0) Int.MAX_VALUE else it
            }

            if (ai != bi) {
                ai.compareTo(bi)
            } else {
                a.compareTo(b)
            }
        }

        val visited = HashSet<String>()
        val order = ArrayList<String>()

        fun visit(name: String) {
            if (name !in selected || !visited.add(name)) {
                return
            }

            needs[name].orEmpty()
                .filter { it in selected }
                .sortedWith(comparator)
                .forEach { visit(it) }

            order += name
        }

        selected
            .filter { it != MAIN }
            .sortedWith(comparator)
            .forEach { visit(it) }

        visit(MAIN)

        require(order.isNotEmpty()) {
            "Native load order is empty"
        }

        require(order.lastOrNull() == MAIN) {
            "Minecraft core is not at the end of the dependency load order"
        }

        val paths = order.map { name ->
            val file = byName[name]
                ?: error("Dependency file disappeared: $name")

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
            Array<String>::class.java
        )

        Log.i(
            TAG,
            "Invoking native loader through NexoraGameClassLoader"
        )

        try {
            loadMethod.invoke(null, paths)
        } catch (e: InvocationTargetException) {
            throw (
                e.targetException
                    ?: e
                )
        }

        loaded = true

        return buildString {
            appendLine("NEXORA PRE-BOOT LIBRARY LOAD")
            appendLine("STAGED LIBRARIES: ${files.size}")
            appendLine("LOAD ORDER COUNT: ${paths.size}")
            appendLine("NATIVE LOADER: GAME CLASSLOADER")
            appendLine("MINECRAFT CORE: LOAD REQUEST COMPLETED")
            appendLine()
            appendLine("LOAD ORDER:")

            order.forEachIndexed { index, name ->
                appendLine("${index + 1}. $name")
            }

            if (skipped.isNotEmpty()) {
                appendLine()
                appendLine("SKIPPED:")

                skipped.forEach {
                    appendLine(it)
                }
            }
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

            require(entrySize >= 56 && entryCount in 1..4096) {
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

                if (tag == 0L) {
                    break
                }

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
            } ?: error(
                "ELF string table not mapped in ${file.name}"
            )

            val stringTableOffset =
                stringSegment.offset +
                    (stringTableAddress - stringSegment.virtualAddress)

            return neededOffsets.map {
                readCString(
                    raf,
                    stringTableOffset + it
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
        require(offset >= 0L && offset < raf.length()) {
            "ELF string offset out of bounds"
        }

        raf.seek(offset)

        val bytes = ArrayList<Byte>()

        while (bytes.size < 512) {
            val value = raf.read()

            if (value <= 0) {
                break
            }

            bytes += value.toByte()
        }

        return bytes.toByteArray().toString(Charsets.UTF_8)
    }
}
