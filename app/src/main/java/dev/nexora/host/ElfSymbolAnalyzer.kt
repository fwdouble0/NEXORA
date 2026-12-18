
package dev.nexora.host

import java.io.File
import java.io.RandomAccessFile

object ElfSymbolAnalyzer {

    private const val SHT_SYMTAB = 2L
    private const val SHT_RELA = 4L
    private const val SHT_REL = 9L
    private const val SHT_DYNSYM = 11L
    private const val ELF64_SYM_SIZE = 24L

    private data class Section(
        val index: Int,
        val type: Long,
        val offset: Long,
        val size: Long,
        val link: Int,
        val entrySize: Long
    )

    private data class SymbolTable(
        val section: Section,
        val strings: Section,
        val count: Long
    )

    private data class RelocationStats(
        val name: String,
        var rela: Long = 0,
        var rel: Long = 0,
        var total: Long = 0,
        var symbolReferences: Long = 0,
        var noSymbolReferences: Long = 0,
        var importedReferences: Long = 0,
        val imports: MutableSet<String> = linkedSetOf(),
        val types: MutableMap<Long, Long> = linkedMapOf(),
        val errors: MutableList<String> = mutableListOf()
    )

    private fun u16(raf: RandomAccessFile): Int {
        val a = raf.read()
        val b = raf.read()
        if (a < 0 || b < 0) error("Unexpected end of ELF")
        return a or (b shl 8)
    }

    private fun u32(raf: RandomAccessFile): Long {
        var value = 0L
        repeat(4) { i ->
            val b = raf.read()
            if (b < 0) error("Unexpected end of ELF")
            value = value or (b.toLong() shl (i * 8))
        }
        return value
    }

    private fun u64(raf: RandomAccessFile): Long {
        var value = 0L
        repeat(8) { i ->
            val b = raf.read()
            if (b < 0) error("Unexpected end of ELF")
            value = value or (b.toLong() shl (i * 8))
        }
        return value
    }

    private fun validRange(
        raf: RandomAccessFile,
        offset: Long,
        size: Long
    ): Boolean {
        return offset >= 0 &&
            size >= 0 &&
            offset <= raf.length() &&
            size <= raf.length() - offset
    }

    private fun validateElf(raf: RandomAccessFile): Boolean {
        if (raf.length() < 64) return false

        raf.seek(0)

        if (raf.read() != 0x7F) return false
        if (raf.read() != 0x45) return false
        if (raf.read() != 0x4C) return false
        if (raf.read() != 0x46) return false

        val elfClass = raf.read()
        val encoding = raf.read()

        if (elfClass != 2 || encoding != 1) return false

        raf.seek(18)
        return u16(raf) == 183
    }

    private fun readSections(
        raf: RandomAccessFile
    ): List<Section> {
        raf.seek(40)
        val sectionOffset = u64(raf)

        raf.seek(58)
        val entrySize = u16(raf)
        val count = u16(raf)

        if (sectionOffset <= 0 ||
            entrySize < 64 ||
            count <= 0
        ) return emptyList()

        val tableSize = entrySize.toLong() * count.toLong()

        if (!validRange(raf, sectionOffset, tableSize)) {
            return emptyList()
        }

        val result = ArrayList<Section>(count)

        repeat(count) { index ->
            val base = sectionOffset + index.toLong() * entrySize

            raf.seek(base + 4)
            val type = u32(raf)

            raf.seek(base + 24)
            val offset = u64(raf)
            val size = u64(raf)
            val link = u32(raf).toInt()

            raf.seek(base + 56)
            val sectionEntrySize = u64(raf)

            result.add(
                Section(
                    index,
                    type,
                    offset,
                    size,
                    link,
                    sectionEntrySize
                )
            )
        }

        return result
    }

    private fun readString(
        raf: RandomAccessFile,
        section: Section,
        index: Long
    ): String {
        if (index < 0 || index >= section.size) return ""

        val start = section.offset + index
        if (!validRange(raf, start, 1)) return ""

        val limit = minOf(4096L, section.size - index)
        val bytes = ByteArray(limit.toInt())

        raf.seek(start)

        var length = 0

        while (length < bytes.size) {
            val b = raf.read()
            if (b < 0 || b == 0) break
            bytes[length++] = b.toByte()
        }

        return String(bytes, 0, length, Charsets.UTF_8)
    }

    private fun getSymbolTables(
        sections: List<Section>
    ): Map<Int, SymbolTable> {
        val result = linkedMapOf<Int, SymbolTable>()

        for (section in sections) {
            if (section.type != SHT_DYNSYM &&
                section.type != SHT_SYMTAB
            ) continue

            if (section.entrySize < ELF64_SYM_SIZE ||
                section.entrySize <= 0
            ) continue

            val strings = sections.getOrNull(section.link) ?: continue

            if (strings.type != 3L) continue

            result[section.index] = SymbolTable(
                section,
                strings,
                section.size / section.entrySize
            )
        }

        return result
    }

    private fun readSymbolName(
        raf: RandomAccessFile,
        table: SymbolTable,
        index: Long
    ): String {
        if (index < 0 || index >= table.count) return ""

        val position =
            table.section.offset + index * table.section.entrySize

        if (!validRange(raf, position, ELF64_SYM_SIZE)) return ""

        raf.seek(position)
        val nameIndex = u32(raf)

        return readString(raf, table.strings, nameIndex)
    }

    // STAGE 5C
    fun analyze(file: File): String {
        if (!file.isFile) {
            return "ELF ANALYSIS FAILED\nFile not found: ${file.name}"
        }

        return try {
            RandomAccessFile(file, "r").use { raf ->

                if (!validateElf(raf)) {
                    error("Invalid ELF64 AArch64 file")
                }

                val sections = readSections(raf)
                val tables = getSymbolTables(sections).values
                    .filter { it.section.type == SHT_DYNSYM }

                if (tables.isEmpty()) {
                    error("Dynamic symbol table not found")
                }

                var total = 0L
                var defined = 0L
                var undefined = 0L
                var global = 0L
                var weak = 0L

                val imports = linkedSetOf<String>()
                val exports = linkedSetOf<String>()

                for (table in tables) {
                    var index = 0L

                    while (index < table.count) {
                        val position =
                            table.section.offset +
                                index * table.section.entrySize

                        if (!validRange(raf, position, ELF64_SYM_SIZE)) {
                            break
                        }

                        raf.seek(position)

                        val nameIndex = u32(raf)
                        val info = raf.read()
                        raf.skipBytes(1)
                        val sectionIndex = u16(raf)

                        if (info < 0) break

                        total++

                        val name = if (nameIndex != 0L) {
                            readString(raf, table.strings, nameIndex)
                        } else ""

                        if (sectionIndex == 0) {
                            undefined++
                            if (name.isNotEmpty()) imports.add(name)
                        } else {
                            defined++
                            if (name.isNotEmpty()) exports.add(name)
                        }

                        when (info ushr 4) {
                            1 -> global++
                            2 -> weak++
                        }

                        index++
                    }
                }

                buildString {
                    appendLine("NEXORA ELF SYMBOL ANALYSIS")
                    appendLine()
                    appendLine("FILE: ${file.name}")
                    appendLine("FORMAT: ELF64 AArch64")
                    appendLine()
                    appendLine("==============================")
                    appendLine("SYMBOL SUMMARY")
                    appendLine("==============================")
                    appendLine("Total symbols: $total")
                    appendLine("Defined symbols: $defined")
                    appendLine("Undefined symbols: $undefined")
                    appendLine("Global symbols: $global")
                    appendLine("Weak symbols: $weak")
                    appendLine("Unique imports: ${imports.size}")
                    appendLine("Unique exports: ${exports.size}")
                    appendLine()
                    appendLine("STATIC ANALYSIS ONLY")
                }
            }
        } catch (e: Exception) {
            "ELF ANALYSIS FAILED\n${e.javaClass.simpleName}: ${e.message}"
        }
    }

    // Internal relocation parser; deliberately has a different name.
    private fun analyzeRelocationFile(file: File): RelocationStats {
        val result = RelocationStats(file.name)

        RandomAccessFile(file, "r").use { raf ->

            if (!validateElf(raf)) {
                result.errors.add("Invalid ELF64 AArch64 file")
                return result
            }

            val sections = readSections(raf)
            val tables = getSymbolTables(sections)

            for (section in sections) {
                val isRela = section.type == SHT_RELA
                val isRel = section.type == SHT_REL

                if (!isRela && !isRel) continue

                val minimumEntrySize = if (isRela) 24L else 16L

                val entrySize = if (section.entrySize >= minimumEntrySize) {
                    section.entrySize
                } else {
                    minimumEntrySize
                }

                if (section.offset < 0 ||
                    section.size < 0 ||
                    !validRange(raf, section.offset, section.size)
                ) {
                    result.errors.add(
                        "Invalid relocation section ${section.index}"
                    )
                    continue
                }

                val count = section.size / entrySize
                val symbolTable = tables[section.link]

                if (isRela) result.rela += count
                else result.rel += count

                var index = 0L

                while (index < count) {
                    val position = section.offset + index * entrySize

                    if (!validRange(raf, position, minimumEntrySize)) {
                        result.errors.add(
                            "Invalid relocation entry in section ${section.index}"
                        )
                        break
                    }

                    raf.seek(position + 8)
                    val info = u64(raf)

                    val symbolIndex = info ushr 32
                    val relocationType = info and 0xFFFFFFFFL

                    result.total++

                    result.types[relocationType] =
                        (result.types[relocationType] ?: 0L) + 1L

                    if (symbolIndex == 0L) {
                        result.noSymbolReferences++
                    } else {
                        result.symbolReferences++

                        if (symbolTable != null &&
                            symbolIndex < symbolTable.count
                        ) {
                            val name = readSymbolName(
                                raf,
                                symbolTable,
                                symbolIndex
                            )

                            val symbolPosition =
                                symbolTable.section.offset +
                                    symbolIndex *
                                    symbolTable.section.entrySize

                            raf.seek(symbolPosition + 6)
                            val symbolSectionIndex = u16(raf)

                            if (symbolSectionIndex == 0 &&
                                name.isNotEmpty()
                            ) {
                                result.importedReferences++
                                result.imports.add(name)
                            }
                        }
                    }

                    index++
                }
            }
        }

        return result
    }

    // STAGE 5I
    fun analyzeRelocations(stagingDir: File): String {
        if (!stagingDir.isDirectory) {
            return "STAGE 5I FAILED\nStaging directory not found."
        }

        val files = stagingDir.listFiles()
            ?.filter {
                it.isFile &&
                    it.extension.equals("so", ignoreCase = true)
            }
            ?.sortedBy { it.name }
            ?: emptyList()

        if (files.isEmpty()) {
            return "STAGE 5I FAILED\nNo staged libraries found."
        }

        return buildString {
            appendLine("NEXORA STAGE 5I")
            appendLine("ARM64 RELOCATION ANALYSIS")
            appendLine()
            appendLine("STAGED LIBRARIES: ${files.size}")
            appendLine()

            var successful = 0
            var failed = 0

            var totalRelocations = 0L
            var totalRela = 0L
            var totalRel = 0L
            var totalSymbolReferences = 0L
            var totalNoSymbolReferences = 0L
            var totalImportedReferences = 0L

            val allImports = linkedSetOf<String>()
            val allTypes = linkedMapOf<Long, Long>()

            for (file in files) {
                appendLine("==============================")
                appendLine("LIBRARY: ${file.name}")
                appendLine("==============================")

                try {
                    val stats = analyzeRelocationFile(file)

                    if (stats.errors.isNotEmpty()) {
                        failed++
                        appendLine("STATUS: ANALYSIS ERROR")
                        stats.errors.forEach { appendLine("ERROR: $it") }
                        appendLine()
                        continue
                    }

                    successful++

                    totalRelocations += stats.total
                    totalRela += stats.rela
                    totalRel += stats.rel
                    totalSymbolReferences += stats.symbolReferences
                    totalNoSymbolReferences += stats.noSymbolReferences
                    totalImportedReferences += stats.importedReferences

                    allImports.addAll(stats.imports)

                    stats.types.forEach { (type, count) ->
                        allTypes[type] =
                            (allTypes[type] ?: 0L) + count
                    }

                    appendLine("STATUS: ANALYSIS COMPLETE")
                    appendLine("Total relocations: ${stats.total}")
                    appendLine("RELA entries: ${stats.rela}")
                    appendLine("REL entries: ${stats.rel}")
                    appendLine("Symbol references: ${stats.symbolReferences}")
                    appendLine("No-symbol references: ${stats.noSymbolReferences}")
                    appendLine("Imported references: ${stats.importedReferences}")
                    appendLine("Unique imported symbols: ${stats.imports.size}")
                    appendLine()
                } catch (e: Exception) {
                    failed++
                    appendLine("STATUS: ANALYSIS FAILED")
                    appendLine("${e.javaClass.simpleName}: ${e.message}")
                    appendLine()
                }
            }

            appendLine("==============================")
            appendLine("STAGE 5I SUMMARY")
            appendLine("==============================")
            appendLine("Successful libraries: $successful")
            appendLine("Failed libraries: $failed")
            appendLine("Total relocations: $totalRelocations")
            appendLine("RELA entries: $totalRela")
            appendLine("REL entries: $totalRel")
            appendLine("Symbol references: $totalSymbolReferences")
            appendLine("No-symbol references: $totalNoSymbolReferences")
            appendLine("Imported references: $totalImportedReferences")
            appendLine("Unique imported symbols: ${allImports.size}")
            appendLine()
            appendLine("RELOCATION TYPE DISTRIBUTION")

            allTypes.entries
                .sortedByDescending { it.value }
                .take(20)
                .forEach { (type, count) ->
                    appendLine(
                        "TYPE 0x${type.toString(16).uppercase()}: $count"
                    )
                }

            appendLine()
            appendLine("STATIC ELF RELOCATION ANALYSIS ONLY.")
            appendLine("This does not prove runtime linker compatibility.")
            appendLine("No Minecraft library was loaded or modified.")
        }
    }
}
