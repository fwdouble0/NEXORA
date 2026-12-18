
package dev.nexora.host

import java.io.File
import java.io.RandomAccessFile

object SymbolCompatibilityAnalyzer {

    private data class Section(
        val type: Long,
        val offset: Long,
        val size: Long,
        val link: Long,
        val entsize: Long
    )

    private data class SymbolData(
        val imports: Set<String>,
        val exports: Set<String>
    )

    private fun parse(file: File): SymbolData {
        RandomAccessFile(file, "r").use { raf ->

            val length = raf.length()

            fun check(offset: Long, size: Long) {
                require(offset >= 0 && size >= 0 &&
                    offset <= length && size <= length - offset) {
                    "ELF bounds error: ${file.name}"
                }
            }

            fun read(offset: Long, size: Int): ByteArray {
                check(offset, size.toLong())
                val data = ByteArray(size)
                raf.seek(offset)
                raf.readFully(data)
                return data
            }

            fun u16(b: ByteArray, p: Int): Long =
                (b[p].toInt() and 255).toLong() or
                ((b[p + 1].toInt() and 255).toLong() shl 8)

            fun u32(b: ByteArray, p: Int): Long {
                var v = 0L
                repeat(4) {
                    v = v or (
                        (b[p + it].toInt() and 255).toLong()
                            shl (it * 8)
                    )
                }
                return v
            }

            fun u64(b: ByteArray, p: Int): Long {
                var v = 0L
                repeat(8) {
                    v = v or (
                        (b[p + it].toInt() and 255).toLong()
                            shl (it * 8)
                    )
                }
                return v
            }

            require(length >= 64) {
                "ELF terlalu kecil: ${file.name}"
            }

            val header = read(0, 64)

            require(
                header[0] == 0x7f.toByte() &&
                header[1] == 0x45.toByte() &&
                header[2] == 0x4c.toByte() &&
                header[3] == 0x46.toByte()
            ) {
                "Invalid ELF: ${file.name}"
            }

            require(
                header[4].toInt() == 2 &&
                header[5].toInt() == 1
            ) {
                "ELF64 Little-endian diperlukan"
            }

            require(u16(header, 18) == 183L) {
                "Bukan ARM64: ${file.name}"
            }

            val shoff = u64(header, 40)
            val shentsize = u16(header, 58)
            val shnum = u16(header, 60)

            require(shentsize >= 64 && shnum in 1..8192) {
                "Section table tidak valid: ${file.name}"
            }

            check(shoff, shentsize * shnum)

            val sections = ArrayList<Section>()

            repeat(shnum.toInt()) { i ->
                val raw = read(
                    shoff + i.toLong() * shentsize,
                    64
                )

                sections.add(
                    Section(
                        type = u32(raw, 4),
                        offset = u64(raw, 24),
                        size = u64(raw, 32),
                        link = u32(raw, 40),
                        entsize = u64(raw, 56)
                    )
                )
            }

            val imports = linkedSetOf<String>()
            val exports = linkedSetOf<String>()

            val symbolSections = sections.filter {
                it.type == 11L
            }

            require(symbolSections.isNotEmpty()) {
                "Dynamic symbol table tidak tersedia: ${file.name}"
            }

            for (symbols in symbolSections) {
                require(symbols.link < sections.size) {
                    "Invalid string table: ${file.name}"
                }

                require(
                    symbols.entsize >= 24 &&
                    symbols.size % symbols.entsize == 0L
                ) {
                    "Invalid symbol entries: ${file.name}"
                }

                val strings = sections[symbols.link.toInt()]

                require(strings.size <= 64L * 1024 * 1024) {
                    "String table terlalu besar: ${file.name}"
                }

                check(strings.offset, strings.size)
                check(symbols.offset, symbols.size)

                val stringData = read(
                    strings.offset,
                    strings.size.toInt()
                )

                fun symbolName(index: Long): String {
                    if (index <= 0 ||
                        index >= stringData.size) return ""

                    val start = index.toInt()
                    var end = start
                    val limit = minOf(
                        stringData.size,
                        start + 4096
                    )

                    while (
                        end < limit &&
                        stringData[end].toInt() != 0
                    ) {
                        end++
                    }

                    return String(
                        stringData,
                        start,
                        end - start,
                        Charsets.UTF_8
                    )
                }

                val count = symbols.size / symbols.entsize

                require(count <= 2_000_000) {
                    "Symbol count terlalu besar: ${file.name}"
                }

                var position = 0L

                while (position < count) {
                    val entries = minOf(
                        2048L,
                        count - position
                    )

                    val byteCount = entries * symbols.entsize

                    require(byteCount <= Int.MAX_VALUE)

                    val batch = read(
                        symbols.offset +
                            position * symbols.entsize,
                        byteCount.toInt()
                    )

                    repeat(entries.toInt()) { i ->
                        val p = (i * symbols.entsize).toInt()

                        val nameIndex = u32(batch, p)
                        val info = batch[p + 4].toInt() and 255
                        val other = batch[p + 5].toInt() and 255
                        val shndx = u16(batch, p + 6)

                        val binding = info shr 4
                        val visibility = other and 3

                        if (nameIndex == 0L) return@repeat

                        val name = symbolName(nameIndex)
                        if (name.isEmpty()) return@repeat

                        if (shndx == 0L) {
                            if (binding == 1 || binding == 2) {
                                imports.add(name)
                            }
                        } else {
                            if (
                                (binding == 1 || binding == 2) &&
                                (visibility == 0 || visibility == 3)
                            ) {
                                exports.add(name)
                            }
                        }
                    }

                    position += entries
                }
            }

            return SymbolData(imports, exports)
        }
    }

    private fun findUnmatched(directory: File): List<String> {
        val target = File(directory, "libminecraftpe.so")

        require(target.isFile) {
            "libminecraftpe.so tidak ditemukan. Jalankan Stage 3."
        }

        val dependencies = directory.listFiles()
            ?.filter {
                it.isFile &&
                it.name.endsWith(".so") &&
                it.name != target.name
            }
            .orEmpty()

        val minecraft = parse(target)
        val providers = linkedSetOf<String>()

        for (file in dependencies) {
            try {
                providers.addAll(parse(file).exports)
            } catch (_: Exception) {
                // Library yang gagal dianalisis tidak dianggap provider.
            }
        }

        return minecraft.imports
            .filter { it !in providers }
            .distinct()
    }

    fun getUnmatchedSymbols(directory: File): List<String> {
        return findUnmatched(directory)
    }

    fun analyze(directory: File): String {
        return try {
            val target = File(directory, "libminecraftpe.so")

            require(target.isFile) {
                "libminecraftpe.so tidak ditemukan. Jalankan Stage 3."
            }

            val dependencies = directory.listFiles()
                ?.filter {
                    it.isFile &&
                    it.name.endsWith(".so") &&
                    it.name != target.name
                }
                .orEmpty()

            val minecraft = parse(target)

            val providers = linkedMapOf<String, MutableSet<String>>()
            var scanned = 0
            val errors = mutableListOf<String>()

            for (file in dependencies) {
                try {
                    val data = parse(file)
                    scanned++

                    for (symbol in data.exports) {
                        providers.getOrPut(symbol) {
                            linkedSetOf()
                        }.add(file.name)
                    }
                } catch (e: Exception) {
                    errors.add("${file.name}: ${e.message}")
                }
            }

            val matched = minecraft.imports.filter {
                providers.containsKey(it)
            }

            val unresolved = minecraft.imports.filter {
                !providers.containsKey(it)
            }

            val percent = if (minecraft.imports.isEmpty()) {
                100.0
            } else {
                matched.size * 100.0 / minecraft.imports.size
            }

            buildString {
                appendLine("NEXORA STAGE 5D")
                appendLine("SYMBOL COMPATIBILITY ANALYSIS")
                appendLine()
                appendLine("TARGET: ${target.name}")
                appendLine("DEPENDENCIES SCANNED: $scanned")
                appendLine()
                appendLine("==============================")
                appendLine("COMPATIBILITY SUMMARY")
                appendLine("==============================")
                appendLine("Required symbols: ${minecraft.imports.size}")
                appendLine("Matched in staging: ${matched.size}")
                appendLine("Not found in staging: ${unresolved.size}")
                appendLine(
                    "Staging match rate: %.2f%%".format(
                        java.util.Locale.US,
                        percent
                    )
                )
                appendLine()
                appendLine("==============================")
                appendLine("MATCHED SYMBOLS")
                appendLine("==============================")

                matched.take(40).forEach {
                    appendLine("[MATCH] $it")
                    providers[it]?.forEach { provider ->
                        appendLine("  -> $provider")
                    }
                }

                appendLine()
                appendLine("==============================")
                appendLine("UNMATCHED SYMBOLS")
                appendLine("==============================")

                unresolved.take(60).forEach {
                    appendLine("[NOT FOUND] $it")
                }

                appendLine()
                appendLine("==============================")
                appendLine("SCAN ERRORS")
                appendLine("==============================")

                if (errors.isEmpty()) {
                    appendLine("None")
                } else {
                    errors.forEach { appendLine(it) }
                }

                appendLine()
                appendLine("STAGE 5D FINISHED")
                appendLine()
                appendLine("Static name comparison only.")
                appendLine(
                    "Unmatched symbols may be provided by Android system libraries."
                )
                appendLine(
                    "Symbol versions and runtime linker namespaces are not verified."
                )
                appendLine("No Minecraft library was loaded.")
            }
        } catch (e: Exception) {
            "STAGE 5D FAILED\n${e.javaClass.simpleName}: ${e.message}"
        }
    }
}
