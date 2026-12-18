
package dev.nexora.host

import java.io.File
import java.io.RandomAccessFile

object ElfSymbolAnalyzer {

    data class Result(
        val fileName: String,
        val total: Long,
        val defined: Long,
        val undefined: Long,
        val global: Long,
        val weak: Long,
        val imports: List<String>,
        val exports: List<String>
    )

    private fun analyzeFile(file: File): Result {
        require(file.isFile && file.length() >= 64) {
            "File ELF tidak ditemukan atau terlalu kecil"
        }

        RandomAccessFile(file, "r").use { raf ->
            val length = raf.length()

            fun check(offset: Long, size: Long) {
                require(offset >= 0 && size >= 0 &&
                    offset <= length && size <= length - offset) {
                    "ELF data berada di luar batas file"
                }
            }

            fun readU16(data: ByteArray, p: Int): Long =
                (data[p].toInt() and 255).toLong() or
                ((data[p + 1].toInt() and 255).toLong() shl 8)

            fun readU32(data: ByteArray, p: Int): Long {
                var v = 0L
                repeat(4) {
                    v = v or
                        ((data[p + it].toInt() and 255).toLong() shl (it * 8))
                }
                return v
            }

            fun readU64(data: ByteArray, p: Int): Long {
                var v = 0L
                repeat(8) {
                    v = v or
                        ((data[p + it].toInt() and 255).toLong() shl (it * 8))
                }
                return v
            }

            fun readAt(offset: Long, size: Int): ByteArray {
                check(offset, size.toLong())
                val data = ByteArray(size)
                raf.seek(offset)
                raf.readFully(data)
                return data
            }

            val header = readAt(0, 64)

            require(
                header[0] == 0x7f.toByte() &&
                header[1] == 0x45.toByte() &&
                header[2] == 0x4c.toByte() &&
                header[3] == 0x46.toByte()
            ) { "Invalid ELF magic" }

            require(
                header[4].toInt() == 2 &&
                header[5].toInt() == 1
            ) { "ELF64 Little-endian diperlukan" }

            require(readU16(header, 18) == 183L) {
                "Library bukan ARM64"
            }

            val shoff = readU64(header, 40)
            val shentsize = readU16(header, 58)
            val shnum = readU16(header, 60)

            require(shentsize >= 64 && shnum in 1..8192) {
                "Section header tidak valid"
            }

            check(shoff, shentsize * shnum)

            data class Section(
                val type: Long,
                val offset: Long,
                val size: Long,
                val link: Long,
                val entsize: Long
            )

            val sections = ArrayList<Section>()

            repeat(shnum.toInt()) { i ->
                val base = shoff + i.toLong() * shentsize
                val raw = readAt(base, 64)

                sections.add(
                    Section(
                        type = readU32(raw, 4),
                        offset = readU64(raw, 24),
                        size = readU64(raw, 32),
                        link = readU32(raw, 40),
                        entsize = readU64(raw, 56)
                    )
                )
            }

            var total = 0L
            var defined = 0L
            var undefined = 0L
            var global = 0L
            var weak = 0L

            val imports = linkedSetOf<String>()
            val exports = linkedSetOf<String>()

            val symbolSections = sections.filter {
                it.type == 11L
            }

            require(symbolSections.isNotEmpty()) {
                "Dynamic symbol table tidak tersedia"
            }

            for (section in symbolSections) {
                require(section.link < sections.size) {
                    "Invalid string table link"
                }

                val strings = sections[section.link.toInt()]

                require(section.entsize >= 24 &&
                    section.size % section.entsize == 0L) {
                    "Invalid symbol entry size"
                }

                check(section.offset, section.size)
                check(strings.offset, strings.size)

                val count = section.size / section.entsize

                require(count <= 2_000_000) {
                    "Symbol count terlalu besar"
                }

                // Cache string table agar tidak membaca disk
                // berulang kali untuk setiap symbol.
                require(strings.size <= 64L * 1024 * 1024) {
                    "String table terlalu besar"
                }

                val stringData = readAt(
                    strings.offset,
                    strings.size.toInt()
                )

                fun readName(index: Long): String {
                    if (index <= 0 || index >= stringData.size) {
                        return ""
                    }

                    val start = index.toInt()
                    var end = start
                    val limit = minOf(
                        stringData.size,
                        start + 4096
                    )

                    while (end < limit &&
                        stringData[end].toInt() != 0) {
                        end++
                    }

                    return String(
                        stringData,
                        start,
                        end - start,
                        Charsets.UTF_8
                    )
                }

                // Membaca tabel simbol secara berkelompok.
                val batchEntries = 2048L
                var position = 0L

                while (position < count) {
                    val entries = minOf(
                        batchEntries,
                        count - position
                    )

                    val byteCount = entries * section.entsize

                    require(byteCount <= Int.MAX_VALUE) {
                        "Batch symbol terlalu besar"
                    }

                    val batch = readAt(
                        section.offset +
                            position * section.entsize,
                        byteCount.toInt()
                    )

                    repeat(entries.toInt()) { i ->
                        val base = (i * section.entsize).toInt()

                        val nameIndex = readU32(batch, base)
                        val info = batch[base + 4].toInt() and 255
                        val shndx = readU16(batch, base + 6)
                        val binding = info shr 4

                        if (nameIndex == 0L) return@repeat

                        val name = readName(nameIndex)
                        if (name.isEmpty()) return@repeat

                        total++

                        if (shndx == 0L) {
                            undefined++
                            if (imports.size < 40) {
                                imports.add(name)
                            }
                        } else {
                            defined++
                            if (binding == 1 || binding == 2) {
                                if (exports.size < 40) {
                                    exports.add(name)
                                }
                            }
                        }

                        if (binding == 1) global++
                        if (binding == 2) weak++
                    }

                    position += entries
                }
            }

            return Result(
                fileName = file.name,
                total = total,
                defined = defined,
                undefined = undefined,
                global = global,
                weak = weak,
                imports = imports.toList(),
                exports = exports.toList()
            )
        }
    }

    fun analyze(file: File): String {
        return try {
            val r = analyzeFile(file)

            buildString {
                appendLine("FILE: ${r.fileName}")
                appendLine("ARCHITECTURE: AArch64")
                appendLine()
                appendLine("DYNAMIC SYMBOL SUMMARY")
                appendLine("Total: ${r.total}")
                appendLine("Defined: ${r.defined}")
                appendLine("Undefined: ${r.undefined}")
                appendLine("Global: ${r.global}")
                appendLine("Weak: ${r.weak}")
                appendLine()
                appendLine("EXPORTED SYMBOLS")
                r.exports.forEach {
                    appendLine("[EXPORT] $it")
                }
                appendLine()
                appendLine("REQUIRED SYMBOLS")
                r.imports.forEach {
                    appendLine("[IMPORT] $it")
                }
                appendLine()
                appendLine("STATIC SYMBOL ANALYSIS COMPLETE")
            }
        } catch (e: Exception) {
            "SYMBOL ANALYSIS FAILED\n" +
                "${e.javaClass.simpleName}: ${e.message}"
        }
    }
}
