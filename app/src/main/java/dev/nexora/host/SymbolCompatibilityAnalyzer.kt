
package dev.nexora.host

import java.io.File
import java.io.RandomAccessFile
import java.util.Locale

object SymbolCompatibilityAnalyzer {

    private data class Section(
        val type: Long,
        val offset: Long,
        val size: Long,
        val link: Long,
        val entsize: Long
    )

    private data class Symbol(
        val name: String,
        val binding: Int,
        val type: Int,
        val visibility: Int,
        val sectionIndex: Long,
        val value: Long,
        val size: Long
    )

    private data class Relocation(
        val symbolName: String,
        val relocationType: Long
    )

    private data class SymbolData(
        val imports: Set<String>,
        val exports: Set<String>,
        val tlsImports: List<Symbol>,
        val tlsExports: List<Symbol>,
        val relocations: List<Relocation>
    )

    private fun parse(file: File): SymbolData {
        RandomAccessFile(file, "r").use { raf ->

            val length = raf.length()

            fun check(offset: Long, size: Long) {
                require(
                    offset >= 0 &&
                    size >= 0 &&
                    offset <= length &&
                    size <= length - offset
                ) {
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
            val tlsImports = mutableListOf<Symbol>()
            val tlsExports = mutableListOf<Symbol>()
            val relocations = mutableListOf<Relocation>()

            val symbolSections = sections.indices.filter {
                sections[it].type == 11L
            }

            require(symbolSections.isNotEmpty()) {
                "Dynamic symbol table tidak tersedia: ${file.name}"
            }

            for (symbolSectionIndex in symbolSections) {

                val symbolSection = sections[symbolSectionIndex]

                require(symbolSection.link < sections.size) {
                    "Invalid string table: ${file.name}"
                }

                require(
                    symbolSection.entsize >= 24 &&
                    symbolSection.size % symbolSection.entsize == 0L
                ) {
                    "Invalid symbol entries: ${file.name}"
                }

                val strings = sections[symbolSection.link.toInt()]

                require(strings.size <= 64L * 1024 * 1024) {
                    "String table terlalu besar: ${file.name}"
                }

                check(strings.offset, strings.size)
                check(symbolSection.offset, symbolSection.size)

                val stringData = read(
                    strings.offset,
                    strings.size.toInt()
                )

                fun symbolName(index: Long): String {
                    if (
                        index <= 0 ||
                        index >= stringData.size
                    ) return ""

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

                val count =
                    symbolSection.size / symbolSection.entsize

                require(count <= 2_000_000) {
                    "Symbol count terlalu besar: ${file.name}"
                }

                val symbolList = ArrayList<Symbol>(
                    count.toInt()
                )

                var position = 0L

                while (position < count) {
                    val entries = minOf(
                        2048L,
                        count - position
                    )

                    val byteCount =
                        entries * symbolSection.entsize

                    require(byteCount <= Int.MAX_VALUE)

                    val batch = read(
                        symbolSection.offset +
                            position * symbolSection.entsize,
                        byteCount.toInt()
                    )

                    repeat(entries.toInt()) { i ->

                        val p =
                            (i * symbolSection.entsize).toInt()

                        val nameIndex = u32(batch, p)
                        val info =
                            batch[p + 4].toInt() and 255
                        val other =
                            batch[p + 5].toInt() and 255

                        val shndx = u16(batch, p + 6)
                        val value = u64(batch, p + 8)
                        val size = u64(batch, p + 16)

                        val binding = info shr 4
                        val type = info and 15
                        val visibility = other and 3

                        val name = symbolName(nameIndex)

                        val symbol = Symbol(
                            name = name,
                            binding = binding,
                            type = type,
                            visibility = visibility,
                            sectionIndex = shndx,
                            value = value,
                            size = size
                        )

                        symbolList.add(symbol)

                        if (
                            name.isNotEmpty() &&
                            (binding == 1 || binding == 2)
                        ) {
                            if (shndx == 0L) {
                                imports.add(name)

                                if (type == 6) {
                                    tlsImports.add(symbol)
                                }
                            } else {
                                if (
                                    visibility == 0 ||
                                    visibility == 3
                                ) {
                                    exports.add(name)

                                    if (type == 6) {
                                        tlsExports.add(symbol)
                                    }
                                }
                            }
                        }
                    }

                    position += entries
                }

                // SHT_RELA = 4, SHT_REL = 9
                // ARM64 ELF64 r_info:
                // upper 32 bits = symbol index
                // lower 32 bits = relocation type

                for (section in sections) {

                    if (
                        section.type != 4L &&
                        section.type != 9L
                    ) continue

                    if (
                        section.link !=
                        symbolSectionIndex.toLong()
                    ) continue

                    val minimumEntrySize =
                        if (section.type == 4L) 24L else 16L

                    if (
                        section.entsize < minimumEntrySize ||
                        section.size % section.entsize != 0L
                    ) continue

                    check(section.offset, section.size)

                    val relocationCount =
                        section.size / section.entsize

                    if (relocationCount > 2_000_000) {
                        continue
                    }

                    var relocationPosition = 0L

                    while (
                        relocationPosition < relocationCount
                    ) {
                        val batchCount = minOf(
                            2048L,
                            relocationCount - relocationPosition
                        )

                        val byteCount =
                            batchCount * section.entsize

                        if (byteCount > Int.MAX_VALUE) break

                        val batch = read(
                            section.offset +
                                relocationPosition * section.entsize,
                            byteCount.toInt()
                        )

                        repeat(batchCount.toInt()) { i ->

                            val p =
                                (i * section.entsize).toInt()

                            val info = u64(batch, p + 8)

                            val symbolIndex =
                                info ushr 32

                            val relocationType =
                                info and 0xffffffffL

                            if (
                                symbolIndex > 0 &&
                                symbolIndex < symbolList.size
                            ) {
                                val symbol =
                                    symbolList[symbolIndex.toInt()]

                                if (symbol.name.isNotEmpty()) {
                                    relocations.add(
                                        Relocation(
                                            symbolName = symbol.name,
                                            relocationType =
                                                relocationType
                                        )
                                    )
                                }
                            }
                        }

                        relocationPosition += batchCount
                    }
                }
            }

            return SymbolData(
                imports = imports,
                exports = exports,
                tlsImports = tlsImports,
                tlsExports = tlsExports,
                relocations = relocations
            )
        }
    }

    private fun findUnmatched(
        directory: File
    ): List<String> {
        val target = File(
            directory,
            "libminecraftpe.so"
        )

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
                // Provider yang gagal dianalisis dilewati.
            }
        }

        return minecraft.imports
            .filter { it !in providers }
            .distinct()
    }

    fun getUnmatchedSymbols(
        directory: File
    ): List<String> {
        return findUnmatched(directory)
    }

    fun analyzeStage5F(
        directory: File
    ): String {
        return try {

            val target = File(
                directory,
                "libminecraftpe.so"
            )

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

            val providerMap =
                linkedMapOf<String, MutableSet<String>>()

            val tlsProviderMap =
                linkedMapOf<String, MutableSet<String>>()

            val errors = mutableListOf<String>()
            var scanned = 0

            for (file in dependencies) {
                try {
                    val data = parse(file)
                    scanned++

                    for (symbol in data.exports) {
                        providerMap.getOrPut(symbol) {
                            linkedSetOf()
                        }.add(file.name)
                    }

                    for (symbol in data.tlsExports) {
                        tlsProviderMap.getOrPut(symbol.name) {
                            linkedSetOf()
                        }.add(file.name)
                    }

                } catch (e: Exception) {
                    errors.add(
                        "${file.name}: ${e.message}"
                    )
                }
            }

            val unmatched = minecraft.imports
                .filter { it !in providerMap }
                .toSet()

            val tlsUnmatched = minecraft.tlsImports
                .filter { it.name in unmatched }

            val relocationMap =
                minecraft.relocations
                    .groupBy { it.symbolName }

            val tlsWithRelocations =
                tlsUnmatched.filter {
                    relocationMap.containsKey(it.name)
                }

            val tlsWithoutRelocations =
                tlsUnmatched.filter {
                    !relocationMap.containsKey(it.name)
                }

            val tlsMatchedInStaging =
                tlsUnmatched.filter {
                    tlsProviderMap.containsKey(it.name)
                }

            val tlsNames = tlsUnmatched
                .map { it.name }
                .distinct()

            buildString {

                appendLine("NEXORA STAGE 5F")
                appendLine("TLS SYMBOL INVESTIGATION")
                appendLine()
                appendLine("TARGET: ${target.name}")
                appendLine("DEPENDENCIES SCANNED: $scanned")
                appendLine("UNMATCHED SYMBOLS: ${unmatched.size}")
                appendLine()

                appendLine("==============================")
                appendLine("TLS ANALYSIS SUMMARY")
                appendLine("==============================")

                appendLine(
                    "Total TLS imports: ${minecraft.tlsImports.size}"
                )

                appendLine(
                    "Unmatched TLS imports: ${tlsUnmatched.size}"
                )

                appendLine(
                    "TLS symbols with relocations: ${tlsWithRelocations.size}"
                )

                appendLine(
                    "TLS symbols without relocations: ${tlsWithoutRelocations.size}"
                )

                appendLine(
                    "TLS symbols found in staging: ${tlsMatchedInStaging.size}"
                )

                appendLine()

                appendLine("==============================")
                appendLine("UNMATCHED TLS SYMBOL DETAILS")
                appendLine("==============================")

                if (tlsUnmatched.isEmpty()) {
                    appendLine("No unmatched TLS imports found.")
                }

                for (symbol in tlsUnmatched) {

                    appendLine()
                    appendLine("SYMBOL: ${symbol.name}")
                    appendLine("TYPE: STT_TLS (6)")
                    appendLine("BINDING: ${bindingName(symbol.binding)}")
                    appendLine(
                        "VISIBILITY: ${visibilityName(symbol.visibility)}"
                    )
                    appendLine(
                        "SECTION INDEX: ${symbol.sectionIndex}"
                    )
                    appendLine("VALUE: ${symbol.value}")
                    appendLine("SIZE: ${symbol.size}")

                    val providers =
                        tlsProviderMap[symbol.name]

                    if (!providers.isNullOrEmpty()) {
                        appendLine(
                            "TLS PROVIDER: ${providers.joinToString()}"
                        )
                    } else {
                        appendLine(
                            "TLS PROVIDER: Not found in staging"
                        )
                    }

                    val symbolRelocations =
                        relocationMap[symbol.name].orEmpty()

                    if (symbolRelocations.isEmpty()) {
                        appendLine(
                            "RELOCATIONS: No matching relocation found"
                        )
                    } else {
                        appendLine(
                            "RELOCATION COUNT: ${symbolRelocations.size}"
                        )

                        symbolRelocations
                            .distinctBy { it.relocationType }
                            .forEach {
                                appendLine(
                                    "  -> ${relocationName(it.relocationType)} (${it.relocationType})"
                                )
                            }
                    }
                }

                appendLine()
                appendLine("==============================")
                appendLine("RELOCATION TYPE REFERENCE")
                appendLine("==============================")

                appendLine("1028 = R_AARCH64_TLS_DTPMOD64")
                appendLine("1029 = R_AARCH64_TLS_DTPREL64")
                appendLine("1030 = R_AARCH64_TLS_TPREL64")
                appendLine("1031 = R_AARCH64_TLSDESC")
                appendLine(
                    "Other values may represent non-TLS or toolchain-specific relocations."
                )

                appendLine()
                appendLine("==============================")
                appendLine("SCAN ERRORS")
                appendLine("==============================")

                if (errors.isEmpty()) {
                    appendLine("None")
                } else {
                    errors.forEach {
                        appendLine(it)
                    }
                }

                appendLine()
                appendLine("STAGE 5F FINISHED")
                appendLine()

                appendLine(
                    "Static ELF symbol and relocation analysis only."
                )

                appendLine(
                    "No Minecraft library was loaded."
                )

                appendLine(
                    "No symbol or relocation was modified."
                )

                appendLine(
                    "TLS availability and runtime relocation compatibility are not proven."
                )

                appendLine(
                    "Relocation entries may be absent from stripped or specially linked ELF files."
                )
            }

        } catch (e: Exception) {
            "NEXORA STAGE 5F FAILED\n" +
                "${e.javaClass.simpleName}: ${e.message}"
        }
    }

    private fun bindingName(binding: Int): String {
        return when (binding) {
            0 -> "LOCAL"
            1 -> "GLOBAL"
            2 -> "WEAK"
            10 -> "GNU_UNIQUE"
            else -> "UNKNOWN ($binding)"
        }
    }

    private fun visibilityName(
        visibility: Int
    ): String {
        return when (visibility) {
            0 -> "DEFAULT"
            1 -> "INTERNAL"
            2 -> "HIDDEN"
            3 -> "PROTECTED"
            else -> "UNKNOWN ($visibility)"
        }
    }

    private fun relocationName(type: Long): String {
        return when (type) {
            1028L -> "R_AARCH64_TLS_DTPMOD64"
            1029L -> "R_AARCH64_TLS_DTPREL64"
            1030L -> "R_AARCH64_TLS_TPREL64"
            1031L -> "R_AARCH64_TLSDESC"
            else -> "OTHER"
        }
    }

    fun analyze(directory: File): String {
        return try {

            val target = File(
                directory,
                "libminecraftpe.so"
            )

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

            val providers =
                linkedMapOf<String, MutableSet<String>>()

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
                    errors.add(
                        "${file.name}: ${e.message}"
                    )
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
                matched.size * 100.0 /
                    minecraft.imports.size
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

                appendLine(
                    "Required symbols: ${minecraft.imports.size}"
                )

                appendLine(
                    "Matched in staging: ${matched.size}"
                )

                appendLine(
                    "Not found in staging: ${unresolved.size}"
                )

                appendLine(
                    "Staging match rate: %.2f%%".format(
                        Locale.US,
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
                    errors.forEach {
                        appendLine(it)
                    }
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
            "STAGE 5D FAILED\n" +
                "${e.javaClass.simpleName}: ${e.message}"
        }
    }
}
