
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

            fun u16(offset: Long): Long {
                check(offset, 2)
                raf.seek(offset)
                val a = raf.read()
                val b = raf.read()
                require(a >= 0 && b >= 0)
                return (a or (b shl 8)).toLong()
            }

            fun u32(offset: Long): Long {
                check(offset, 4)
                raf.seek(offset)
                var v = 0L
                repeat(4) { i ->
                    val b = raf.read()
                    require(b >= 0)
                    v = v or (b.toLong() shl (8 * i))
                }
                return v
            }

            fun u64(offset: Long): Long {
                check(offset, 8)
                raf.seek(offset)
                var v = 0L
                repeat(8) { i ->
                    val b = raf.read()
                    require(b >= 0)
                    v = v or (b.toLong() shl (8 * i))
                }
                return v
            }

            val magic = ByteArray(4)
            raf.seek(0)
            raf.readFully(magic)

            require(magic.contentEquals(
                byteArrayOf(0x7f, 0x45, 0x4c, 0x46)
            )) { "Invalid ELF magic" }

            raf.seek(4)
            require(raf.read() == 2 && raf.read() == 1) {
                "ELF64 Little-endian diperlukan"
            }

            require(u16(18) == 183L) {
                "Library bukan ARM64"
            }

            val shoff = u64(40)
            val shentsize = u16(58)
            val shnum = u16(60)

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

                sections.add(
                    Section(
                        type = u32(base + 4),
                        offset = u64(base + 24),
                        size = u64(base + 32),
                        link = u32(base + 40),
                        entsize = u64(base + 56)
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

                fun readName(index: Long): String {
                    require(index < strings.size)
                    val start = strings.offset + index
                    check(start, 1)

                    raf.seek(start)
                    val bytes = ArrayList<Byte>()

                    repeat(minOf(4096L, strings.size - index).toInt()) {
                        val b = raf.read()
                        if (b <= 0) return@repeat
                        bytes.add(b.toByte())
                    }

                    return bytes.toByteArray().toString(Charsets.UTF_8)
                        .trimEnd('\u0000')
                }

                repeat(count.toInt()) { i ->
                    val base = section.offset + i.toLong() * section.entsize

                    val nameIndex = u32(base)
                    val info = u16(base + 4)
                    val shndx = u16(base + 6)
                    val binding = info shr 4

                    if (nameIndex == 0L) return@repeat

                    val name = readName(nameIndex)
                    if (name.isEmpty()) return@repeat

                    total++

                    if (shndx == 0L) {
                        undefined++
                        if (imports.size < 40) imports.add(name)
                    } else {
                        defined++
                        if (binding == 1L || binding == 2L) {
                            if (exports.size < 40) exports.add(name)
                        }
                    }

                    if (binding == 1L) global++
                    if (binding == 2L) weak++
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
