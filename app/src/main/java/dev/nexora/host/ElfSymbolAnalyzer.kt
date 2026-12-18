
package dev.nexora.host

import java.io.File
import java.io.RandomAccessFile

object ElfSymbolAnalyzer {

    private data class Section(
        val type: Long,
        val offset: Long,
        val size: Long,
        val link: Long,
        val info: Long,
        val entsize: Long
    )

    private data class ElfData(
        val raf: RandomAccessFile,
        val length: Long,
        val sections: List<Section>
    )

    private data class RelocationResult(
        val fileName: String,
        val totalRelocations: Long,
        val relaCount: Long,
        val relCount: Long,
        val symbolRelocations: Long,
        val noSymbolRelocations: Long,
        val importedReferences: Long,
        val uniqueImports: List<String>,
        val relocationTypes: Map<Long, Long>,
        val errors: List<String>
    )

    private fun u16(data: ByteArray, p: Int): Long =
        (data[p].toInt() and 255).toLong() or
            ((data[p + 1].toInt() and 255).toLong() shl 8)

    private fun u32(data: ByteArray, p: Int): Long {
        var value = 0L
        repeat(4) {
            value = value or
                ((data[p + it].toInt() and 255).toLong() shl (it * 8))
        }
        return value
    }

    private fun u64(data: ByteArray, p: Int): Long {
        var value = 0L
        repeat(8) {
            value = value or
                ((data[p + it].toInt() and 255L) shl (it * 8))
        }
        return value
    }

    private fun checkBounds(
        length: Long,
        offset: Long,
        size: Long
    ) {
        require(
            offset >= 0 &&
            size >= 0 &&
            offset <= length &&
            size <= length - offset
        ) {
            "ELF data berada di luar batas file"
        }
    }

    private fun readAt(
        raf: RandomAccessFile,
        length: Long,
        offset: Long,
        size: Int
    ): ByteArray {
        checkBounds(length, offset, size.toLong())
        val data = ByteArray(size)
        raf.seek(offset)
        raf.readFully(data)
        return data
    }

    private fun openElf(file: File): ElfData {
        require(file.isFile && file.length() >= 64) {
            "File ELF tidak ditemukan atau terlalu kecil: ${file.name}"
        }

        val raf = RandomAccessFile(file, "r")

        try {
            val length = raf.length()
            val header = readAt(raf, length, 0, 64)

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

            require(u16(header, 18) == 183L) {
                "Library bukan ARM64"
            }

            val shoff = u64(header, 40)
            val shentsize = u16(header, 58)
            val shnum = u16(header, 60)

            require(shentsize >= 64 && shnum in 1..8192) {
                "Section header tidak valid"
            }

            checkBounds(length, shoff, shentsize * shnum)

            val sections = ArrayList<Section>()

            repeat(shnum.toInt()) { index ->
                val base = shoff + index.toLong() * shentsize
                val raw = readAt(raf, length, base, 64)

                sections.add(
                    Section(
                        type = u32(raw, 4),
                        offset = u64(raw, 24),
                        size = u64(raw, 32),
                        link = u32(raw, 40),
                        info = u32(raw, 44),
                        entsize = u64(raw, 56)
                    )
                )
            }

            return ElfData(raf, length, sections)
        } catch (e: Exception) {
            raf.close()
            throw e
        }
    }

    private fun readString(
        data: ByteArray,
        index: Long
    ): String {
        if (index <= 0 || index >= data.size) return ""

        val start = index.toInt()
        var end = start
        val limit = minOf(data.size, start + 4096)

        while (end < limit && data[end].toInt() != 0) {
            end++
        }

        return String(
            data,
            start,
            end - start,
            Charsets.UTF_8
        )
    }

    private fun relocationTypeName(type: Long): String {
        return when (type) {
            0L -> "R_AARCH64_NONE"
            257L -> "R_AARCH64_ABS64"
            258L -> "R_AARCH64_ABS32"
            260L -> "R_AARCH64_PREL64"
            261L -> "R_AARCH64_PREL32"
            1024L -> "R_AARCH64_COPY"
            1025L -> "R_AARCH64_GLOB_DAT"
            1026L -> "R_AARCH64_JUMP_SLOT"
            1027L -> "R_AARCH64_RELATIVE"
            1028L -> "R_AARCH64_TLS_DTPMOD"
            1029L -> "R_AARCH64_TLS_DTPREL"
            1030L -> "R_AARCH64_TLS_TPREL"
            1031L -> "R_AARCH64_TLSDESC"
            1032L -> "R_AARCH64_IRELATIVE"
            else -> "AARCH64_TYPE_$type"
        }
    }

    private fun analyzeRelocations(file: File): RelocationResult {
        val elf = openElf(file)

        elf.raf.use { raf ->
            val sections = elf.sections
            val imports = linkedSetOf<String>()
            val types = linkedMapOf<Long, Long>()
            val errors = mutableListOf<String>()

            var total = 0L
            var relaCount = 0L
            var relCount = 0L
            var symbolRelocations = 0L
            var noSymbolRelocations = 0L
            var importedReferences = 0L

            val symbolSections = sections.mapIndexedNotNull { index, section ->
                if (section.type == 11L || section.type == 2L) {
                    index to section
                } else {
                    null
                }
            }.toMap()

            val stringTables = mutableMapOf<Int, ByteArray>()

            fun getStringTable(index: Int): ByteArray {
                return stringTables.getOrPut(index) {
                    require(index in sections.indices) {
                        "Invalid string table index"
                    }

                    val section = sections[index]

                    require(section.size <= 64L * 1024 * 1024) {
                        "String table terlalu besar"
                    }

                    readAt(
                        raf,
                        elf.length,
                        section.offset,
                        section.size.toInt()
                    )
                }
            }

            val relocationSections = sections.filter {
                it.type == 4L || it.type == 9L
            }

            require(relocationSections.isNotEmpty()) {
                "Relocation sections tidak ditemukan"
            }

            for (relSection in relocationSections) {
                try {
                    val isRela = relSection.type == 4L
                    val expectedSize = if (isRela) 24L else 16L

                    require(relSection.entsize >= expectedSize) {
                        "Invalid relocation entry size"
                    }

                    require(relSection.size % relSection.entsize == 0L) {
                        "Invalid relocation section size"
                    }

                    checkBounds(
                        elf.length,
                        relSection.offset,
                        relSection.size
                    )

                    val symbolSection = symbolSections[
                        relSection.link.toInt()
                    ]

                    if (symbolSection == null) {
                        errors.add(
                            "Relocation section tanpa symbol table yang dikenali"
                        )
                        continue
                    }

                    val symbolIndex = relSection.link.toInt()
                    val stringsIndex = symbolSection.link.toInt()

                    require(stringsIndex in sections.indices) {
                        "Invalid symbol string table"
                    }

                    val strings = getStringTable(stringsIndex)

                    require(symbolSection.entsize >= 24L) {
                        "Invalid dynamic symbol entry size"
                    }

                    val symbolCount =
                        symbolSection.size / symbolSection.entsize

                    val count = relSection.size / relSection.entsize

                    require(count <= 5_000_000L) {
                        "Relocation count terlalu besar"
                    }

                    var position = 0L

                    while (position < count) {
                        val batchEntries = minOf(
                            1024L,
                            count - position
                        )

                        val byteCount = batchEntries * relSection.entsize

                        require(byteCount <= Int.MAX_VALUE) {
                            "Relocation batch terlalu besar"
                        }

                        val batch = readAt(
                            raf,
                            elf.length,
                            relSection.offset +
                                position * relSection.entsize,
                            byteCount.toInt()
                        )

                        repeat(batchEntries.toInt()) { i ->
                            val base =
                                (i * relSection.entsize).toInt()

                            val info = u64(batch, base + 8)
                            val type = info and 0xffffffffL
                            val sym = info ushr 32

                            total++

                            if (isRela) relaCount++ else relCount++

                            types[type] = (types[type] ?: 0L) + 1L

                            if (sym == 0L) {
                                noSymbolRelocations++
                                return@repeat
                            }

                            symbolRelocations++

                            if (sym >= symbolCount) {
                                errors.add(
                                    "Symbol index di luar batas: $sym"
                                )
                                return@repeat
                            }

                            val symbolOffset =
                                symbolSection.offset +
                                    sym * symbolSection.entsize

                            val symbol = readAt(
                                raf,
                                elf.length,
                                symbolOffset,
                                24
                            )

                            val nameIndex = u32(symbol, 0)
                            val sectionIndex = u16(symbol, 6)

                            if (sectionIndex == 0L) {
                                val name = readString(strings, nameIndex)

                                if (name.isNotEmpty()) {
                                    importedReferences++

                                    if (imports.size < 200) {
                                        imports.add(name)
                                    }
                                }
                            }
                        }

                        position += batchEntries
                    }

                } catch (e: Exception) {
                    errors.add(
                        "${e.javaClass.simpleName}: ${e.message}"
                    )
                }
            }

            return RelocationResult(
                fileName = file.name,
                totalRelocations = total,
                relaCount = relaCount,
                relCount = relCount,
                symbolRelocations = symbolRelocations,
                noSymbolRelocations = noSymbolRelocations,
                importedReferences = importedReferences,
                uniqueImports = imports.toList(),
                relocationTypes = types,
                errors = errors.distinct()
            )
        }
    }

    fun analyzeRelocations(stagingDir: File): String {
        return try {
            require(stagingDir.isDirectory) {
                "Staging directory tidak ditemukan"
            }

            val target = File(stagingDir, "libminecraftpe.so")

            val result = analyzeRelocations(target)

            buildString {
                appendLine("NEXORA STAGE 5I")
                appendLine("ARM64 RELOCATION COMPATIBILITY ANALYSIS")
                appendLine()
                appendLine("TARGET: ${result.fileName}")
                appendLine("ARCHITECTURE: AArch64")
                appendLine()
                appendLine("==============================")
                appendLine("RELOCATION SUMMARY")
                appendLine("==============================")
                appendLine("Total relocations: ${result.totalRelocations}")
                appendLine("RELA entries: ${result.relaCount}")
                appendLine("REL entries: ${result.relCount}")
                appendLine("Symbol relocations: ${result.symbolRelocations}")
                appendLine("No-symbol relocations: ${result.noSymbolRelocations}")
                appendLine("References to undefined symbols: ${result.importedReferences}")
                appendLine("Unique imported symbols found: ${result.uniqueImports.size}")
                appendLine()
                appendLine("==============================")
                appendLine("RELOCATION TYPES")
                appendLine("==============================")

                result.relocationTypes.entries
                    .sortedByDescending { it.value }
                    .forEach {
                        appendLine(
                            "${relocationTypeName(it.key)}: ${it.value}"
                        )
                    }

                appendLine()
                appendLine("==============================")
                appendLine("IMPORTED SYMBOLS USED BY RELOCATIONS")
                appendLine("==============================")

                if (result.uniqueImports.isEmpty()) {
                    appendLine("No imported symbols found in parsed relocations.")
                } else {
                    result.uniqueImports.forEach {
                        appendLine("[RELOCATION IMPORT] $it")
                    }
                }

                appendLine()
                appendLine("==============================")
                appendLine("ANALYSIS ERRORS")
                appendLine("==============================")

                if (result.errors.isEmpty()) {
                    appendLine("None")
                } else {
                    result.errors.forEach {
                        appendLine(it)
                    }
                }

                appendLine()
                appendLine("STAGE 5I ANALYSIS FINISHED")
                appendLine()
                appendLine(
                    "Static relocation metadata analysis only."
                )
                appendLine(
                    "This does not prove symbol provider or ABI compatibility."
                )
                appendLine(
                    "No Minecraft library was loaded or modified."
                )
            }
        } catch (e: Exception) {
            "NEXORA STAGE 5I FAILED\n" +
                "${e.javaClass.simpleName}: ${e.message}"
        }
    }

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
        val elf = openElf(file)

        elf.raf.use { raf ->
            var total = 0L
            var defined = 0L
            var undefined = 0L
            var global = 0L
            var weak = 0L

            val imports = linkedSetOf<String>()
            val exports = linkedSetOf<String>()

            for (section in elf.sections.filter { it.type == 11L }) {
                require(section.link < elf.sections.size) {
                    "Invalid string table link"
                }

                val strings = elf.sections[section.link.toInt()]

                require(section.entsize >= 24L &&
                    section.size % section.entsize == 0L) {
                    "Invalid symbol entry size"
                }

                checkBounds(elf.length, section.offset, section.size)
                checkBounds(elf.length, strings.offset, strings.size)

                require(strings.size <= 64L * 1024 * 1024) {
                    "String table terlalu besar"
                }

                val stringData = readAt(
                    raf,
                    elf.length,
                    strings.offset,
                    strings.size.toInt()
                )

                val count = section.size / section.entsize

                require(count <= 2_000_000L) {
                    "Symbol count terlalu besar"
                }

                var position = 0L

                while (position < count) {
                    val entries = minOf(2048L, count - position)
                    val byteCount = entries * section.entsize

                    val batch = readAt(
                        raf,
                        elf.length,
                        section.offset + position * section.entsize,
                        byteCount.toInt()
                    )

                    repeat(entries.toInt()) { i ->
                        val base = (i * section.entsize).toInt()

                        val nameIndex = u32(batch, base)
                        val info = batch[base + 4].toInt() and 255
                        val shndx = u16(batch, base + 6)
                        val binding = info shr 4

                        if (nameIndex == 0L) return@repeat

                        val name = readString(stringData, nameIndex)
                        if (name.isEmpty()) return@repeat

                        total++

                        if (shndx == 0L) {
                            undefined++
                            if (imports.size < 40) imports.add(name)
                        } else {
                            defined++
                            if (binding == 1 || binding == 2) {
                                if (exports.size < 40) exports.add(name)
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
                r.exports.forEach { appendLine("[EXPORT] $it") }
                appendLine()
                appendLine("REQUIRED SYMBOLS")
                r.imports.forEach { appendLine("[IMPORT] $it") }
                appendLine()
                appendLine("STATIC SYMBOL ANALYSIS COMPLETE")
            }
        } catch (e: Exception) {
            "SYMBOL ANALYSIS FAILED\n" +
                "${e.javaClass.simpleName}: ${e.message}"
        }
    }
}
