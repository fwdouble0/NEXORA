
package dev.nexora.host

import java.io.File
import java.io.RandomAccessFile
import java.util.Locale

object ElfVersionAnalyzer {

    private const val SHT_DYNSYM = 11L
    private const val SHT_GNU_VERDEF = 0x6ffffffdL
    private const val SHT_GNU_VERNEED = 0x6ffffffeL
    private const val SHT_GNU_VERSYM = 0x6fffffffL

    private data class Section(
        val nameIndex: Long,
        val type: Long,
        val offset: Long,
        val size: Long,
        val link: Long,
        val entsize: Long
    )

    private data class VersionEntry(
        val index: Int,
        val name: String,
        val source: String
    )

    private data class SymbolVersion(
        val name: String,
        val index: Int,
        val hidden: Boolean,
        val versionName: String?,
        val source: String?
    )

    private data class Result(
        val fileName: String,
        val sectionsFound: Int,
        val dynamicSymbols: Int,
        val versionedSymbols: Int,
        val unversionedSymbols: Int,
        val neededVersions: List<VersionEntry>,
        val providedVersions: List<VersionEntry>,
        val symbols: List<SymbolVersion>,
        val errors: List<String>
    )

    private fun analyzeFile(file: File): Result {
        require(file.isFile && file.length() >= 64) {
            "ELF tidak ditemukan atau terlalu kecil"
        }

        return RandomAccessFile(file, "r").use { raf ->

            val fileLength = raf.length()

            fun check(offset: Long, size: Long) {
                require(
                    offset >= 0 &&
                    size >= 0 &&
                    offset <= fileLength &&
                    size <= fileLength - offset
                ) {
                    "ELF bounds error"
                }
            }

            fun readAt(offset: Long, size: Int): ByteArray {
                check(offset, size.toLong())
                val data = ByteArray(size)
                raf.seek(offset)
                raf.readFully(data)
                return data
            }

            fun u16(b: ByteArray, p: Int): Int =
                (b[p].toInt() and 255) or
                ((b[p + 1].toInt() and 255) shl 8)

            fun u32(b: ByteArray, p: Int): Long {
                var value = 0L
                repeat(4) {
                    value = value or (
                        (b[p + it].toInt() and 255).toLong()
                            shl (it * 8)
                    )
                }
                return value
            }

            fun u64(b: ByteArray, p: Int): Long {
                var value = 0L
                repeat(8) {
                    value = value or (
                        (b[p + it].toInt() and 255).toLong()
                            shl (it * 8)
                    )
                }
                return value
            }

            val header = readAt(0, 64)

            require(
                header[0] == 0x7f.toByte() &&
                header[1] == 0x45.toByte() &&
                header[2] == 0x4c.toByte() &&
                header[3] == 0x46.toByte()
            ) {
                "Invalid ELF magic"
            }

            require(
                header[4].toInt() == 2 &&
                header[5].toInt() == 1
            ) {
                "ELF64 Little-endian diperlukan"
            }

            require(u16(header, 18) == 183) {
                "Library bukan ARM64"
            }

            val shoff = u64(header, 40)
            val shentsize = u16(header, 58)
            val shnum = u16(header, 60)
            val shstrndx = u16(header, 62)

            require(
                shentsize >= 64 &&
                shnum in 1..8192 &&
                shstrndx < shnum
            ) {
                "Section header tidak valid"
            }

            check(shoff, shentsize.toLong() * shnum)

            val sections = ArrayList<Section>()

            repeat(shnum) { i ->
                val raw = readAt(
                    shoff + i.toLong() * shentsize,
                    64
                )

                sections.add(
                    Section(
                        nameIndex = u32(raw, 0),
                        type = u32(raw, 4),
                        offset = u64(raw, 24),
                        size = u64(raw, 32),
                        link = u32(raw, 40),
                        entsize = u64(raw, 56)
                    )
                )
            }

            val shstr = sections[shstrndx]

            require(shstr.size <= 64L * 1024 * 1024)
            check(shstr.offset, shstr.size)

            val sectionStrings = readAt(
                shstr.offset,
                shstr.size.toInt()
            )

            fun readString(data: ByteArray, index: Long): String {
                if (index < 0 || index >= data.size) return ""

                val start = index.toInt()
                var end = start
                val limit = minOf(data.size, start + 4096)

                while (
                    end < limit &&
                    data[end].toInt() != 0
                ) {
                    end++
                }

                return String(
                    data,
                    start,
                    end - start,
                    Charsets.UTF_8
                )
            }

            val sectionNames = sections.map {
                readString(sectionStrings, it.nameIndex)
            }

            val errors = mutableListOf<String>()
            val neededVersions = linkedMapOf<Int, VersionEntry>()
            val providedVersions = linkedMapOf<Int, VersionEntry>()
            val symbolResults = mutableListOf<SymbolVersion>()

            val dynsymSections = sections.indices.filter {
                sections[it].type == SHT_DYNSYM
            }

            require(dynsymSections.isNotEmpty()) {
                "Dynamic symbol table tidak tersedia"
            }

            var totalSymbols = 0
            var versionedSymbols = 0
            var unversionedSymbols = 0
            var sectionsFound = 0

            // GNU version requirements.
            for (i in sections.indices) {
                val section = sections[i]
                if (section.type != SHT_GNU_VERNEED) continue

                sectionsFound++

                try {
                    require(section.link < sections.size)

                    val strSection = sections[section.link.toInt()]
                    require(strSection.size <= 64L * 1024 * 1024)
                    check(strSection.offset, strSection.size)

                    val strings = readAt(
                        strSection.offset,
                        strSection.size.toInt()
                    )

                    var cursor = 0L
                    var records = 0

                    while (
                        cursor + 16 <= section.size &&
                        records < 10000
                    ) {
                        val raw = readAt(section.offset + cursor, 16)

                        val count = u16(raw, 2)
                        val fileName = readString(strings, u32(raw, 4))
                        val auxOffset = u32(raw, 8)
                        val next = u32(raw, 12)

                        if (auxOffset > 0) {
                            var auxCursor = cursor + auxOffset
                            var auxRecords = 0

                            while (
                                auxRecords < count &&
                                auxCursor + 16 <= section.size
                            ) {
                                val aux = readAt(
                                    section.offset + auxCursor,
                                    16
                                )

                                val other = u16(aux, 6) and 0x7fff
                                val name = readString(
                                    strings,
                                    u32(aux, 8)
                                )
                                val auxNext = u32(aux, 12)

                                if (other > 1 && name.isNotEmpty()) {
                                    neededVersions.putIfAbsent(
                                        other,
                                        VersionEntry(
                                            other,
                                            name,
                                            fileName
                                        )
                                    )
                                }

                                auxRecords++
                                if (auxNext == 0L) break
                                auxCursor += auxNext
                            }
                        }

                        records++
                        if (next == 0L) break
                        cursor += next
                    }
                } catch (e: Exception) {
                    errors.add("${sectionNames[i]}: ${e.message}")
                }
            }

            // GNU version definitions.
            for (i in sections.indices) {
                val section = sections[i]
                if (section.type != SHT_GNU_VERDEF) continue

                sectionsFound++

                try {
                    require(section.link < sections.size)

                    val strSection = sections[section.link.toInt()]
                    require(strSection.size <= 64L * 1024 * 1024)
                    check(strSection.offset, strSection.size)

                    val strings = readAt(
                        strSection.offset,
                        strSection.size.toInt()
                    )

                    var cursor = 0L
                    var records = 0

                    while (
                        cursor + 20 <= section.size &&
                        records < 10000
                    ) {
                        val raw = readAt(section.offset + cursor, 20)

                        val index = u16(raw, 4) and 0x7fff
                        val count = u16(raw, 6)
                        val auxOffset = u32(raw, 12)
                        val next = u32(raw, 16)

                        if (auxOffset > 0 && count > 0) {
                            val auxPosition = cursor + auxOffset

                            require(auxPosition + 8 <= section.size) {
                                "Invalid verdef auxiliary offset"
                            }

                            val aux = readAt(
                                section.offset + auxPosition,
                                8
                            )

                            val name = readString(
                                strings,
                                u32(aux, 0)
                            )

                            if (index > 1 && name.isNotEmpty()) {
                                providedVersions.putIfAbsent(
                                    index,
                                    VersionEntry(index, name, file.name)
                                )
                            }
                        }

                        records++
                        if (next == 0L) break
                        cursor += next
                    }
                } catch (e: Exception) {
                    errors.add("${sectionNames[i]}: ${e.message}")
                }
            }

            // Match GNU versym entries to dynamic symbols.
            for (dynIndex in dynsymSections) {
                val dynsym = sections[dynIndex]

                try {
                    require(dynsym.link < sections.size)

                    require(
                        dynsym.entsize >= 24 &&
                        dynsym.size % dynsym.entsize == 0L
                    )

                    val strSection = sections[dynsym.link.toInt()]
                    require(strSection.size <= 64L * 1024 * 1024)
                    check(strSection.offset, strSection.size)

                    val strings = readAt(
                        strSection.offset,
                        strSection.size.toInt()
                    )

                    val count = dynsym.size / dynsym.entsize

                    require(count <= 2_000_000)

                    val versymIndex = sections.indices.firstOrNull {
                        sections[it].type == SHT_GNU_VERSYM &&
                        sections[it].link == dynIndex.toLong()
                    }

                    val versym = versymIndex?.let { sections[it] }

                    if (versym != null) {
                        check(versym.offset, versym.size)
                        require(versym.size >= count * 2)
                    }

                    var position = 0L

                    while (position < count) {
                        val entries = minOf(2048L, count - position)
                        val bytes = entries * dynsym.entsize

                        require(bytes <= Int.MAX_VALUE)

                        val batch = readAt(
                            dynsym.offset + position * dynsym.entsize,
                            bytes.toInt()
                        )

                        val versionBatch = if (versym != null) {
                            readAt(
                                versym.offset + position * 2,
                                (entries * 2).toInt()
                            )
                        } else null

                        repeat(entries.toInt()) { j ->
                            val p = (j * dynsym.entsize).toInt()
                            val nameIndex = u32(batch, p)

                            if (nameIndex == 0L) return@repeat

                            val name = readString(strings, nameIndex)
                            if (name.isEmpty()) return@repeat

                            val shndx = u16(batch, p + 6)

                            val versionRaw = versionBatch?.let {
                                u16(it, j * 2)
                            }

                            if (versionRaw == null) {
                                unversionedSymbols++
                                return@repeat
                            }

                            totalSymbols++

                            val hidden = (versionRaw and 0x8000) != 0
                            val versionIndex = versionRaw and 0x7fff

                            if (versionIndex <= 1) {
                                unversionedSymbols++
                                return@repeat
                            }

                            versionedSymbols++

                            val versionEntry =
                                if (shndx == 0) {
                                    neededVersions[versionIndex]
                                } else {
                                    providedVersions[versionIndex]
                                }

                            if (symbolResults.size < 300) {
                                symbolResults.add(
                                    SymbolVersion(
                                        name,
                                        versionIndex,
                                        hidden,
                                        versionEntry?.name,
                                        versionEntry?.source
                                    )
                                )
                            }
                        }

                        position += entries
                    }
                } catch (e: Exception) {
                    errors.add("DYNSYM[$dynIndex]: ${e.message}")
                }
            }

            Result(
                file.name,
                sectionsFound,
                totalSymbols,
                versionedSymbols,
                unversionedSymbols,
                neededVersions.values.toList(),
                providedVersions.values.toList(),
                symbolResults,
                errors
            )
        }
    }

    fun analyze(directory: File): String {
        return try {
            val target = File(directory, "libminecraftpe.so")

            require(target.isFile) {
                "libminecraftpe.so tidak ditemukan. Jalankan Stage 3."
            }

            val result = analyzeFile(target)

            val dependencies = directory.listFiles()
                ?.filter {
                    it.isFile &&
                    it.name.endsWith(".so") &&
                    it.name != target.name
                }
                .orEmpty()

            val dependencyResults = mutableListOf<Result>()
            val dependencyErrors = mutableListOf<String>()

            for (file in dependencies) {
                try {
                    dependencyResults.add(analyzeFile(file))
                } catch (e: Exception) {
                    dependencyErrors.add("${file.name}: ${e.message}")
                }
            }

            val availableVersions = dependencyResults
                .flatMap { it.providedVersions }
                .groupBy { it.name }

            val matched = result.neededVersions.filter {
                availableVersions.containsKey(it.name)
            }

            val unmatched = result.neededVersions.filter {
                !availableVersions.containsKey(it.name)
            }

            val matchRate = if (result.neededVersions.isEmpty()) {
                0.0
            } else {
                matched.size * 100.0 / result.neededVersions.size
            }

            buildString {
                appendLine("NEXORA STAGE 5G")
                appendLine("ELF SYMBOL VERSION ANALYSIS")
                appendLine()
                appendLine("TARGET: ${result.fileName}")
                appendLine("DEPENDENCIES ANALYZED: ${dependencyResults.size}")
                appendLine()
                appendLine("==============================")
                appendLine("VERSION ANALYSIS SUMMARY")
                appendLine("==============================")
                appendLine("GNU version sections found: ${result.sectionsFound}")
                appendLine("Dynamic symbols with version entries: ${result.versionedSymbols}")
                appendLine("Dynamic symbols without version entries: ${result.unversionedSymbols}")
                appendLine("Required version definitions: ${result.neededVersions.size}")
                appendLine("Provided version definitions in target: ${result.providedVersions.size}")
                appendLine("Required versions matched by staging: ${matched.size}")
                appendLine("Required versions not found in staging: ${unmatched.size}")
                appendLine(
                    "Staging version-name match rate: ${
                        String.format(Locale.US, "%.2f", matchRate)
                    }%"
                )

                appendLine()
                appendLine("==============================")
                appendLine("REQUIRED GNU VERSIONS")
                appendLine("==============================")

                result.neededVersions.forEach {
                    appendLine(
                        "[REQUIRED] ${it.name} | dependency=${it.source} | index=${it.index}"
                    )

                    val providers = availableVersions[it.name]
                    if (!providers.isNullOrEmpty()) {
                        providers.forEach {
                            appendLine("  [PROVIDER] ${it.source}")
                        }
                    } else {
                        appendLine("  [NOT FOUND IN STAGING]")
                    }
                }

                appendLine()
                appendLine("==============================")
                appendLine("TARGET PROVIDED VERSIONS")
                appendLine("==============================")

                if (result.providedVersions.isEmpty()) {
                    appendLine("No GNU version definitions found.")
                }

                result.providedVersions.forEach {
                    appendLine("[DEFINED] ${it.name} | index=${it.index}")
                }

                appendLine()
                appendLine("==============================")
                appendLine("VERSIONED SYMBOL SAMPLES")
                appendLine("==============================")

                result.symbols.take(80).forEach {
                    val state = when {
                        it.versionName == null -> "VERSION NAME UNKNOWN"
                        it.source == null -> "PROVIDER UNKNOWN"
                        else -> "VERSION METADATA FOUND"
                    }

                    appendLine(
                        "[$state] ${it.name} | index=${it.index} | version=${it.versionName ?: "unknown"} | hidden=${it.hidden}"
                    )
                }

                appendLine()
                appendLine("==============================")
                appendLine("ANALYSIS ERRORS")
                appendLine("==============================")

                val allErrors = result.errors + dependencyErrors

                if (allErrors.isEmpty()) appendLine("None")
                else allErrors.forEach { appendLine(it) }

                appendLine()
                appendLine("STAGE 5G FINISHED")
                appendLine()
                appendLine("Static GNU ELF version metadata analysis only.")
                appendLine("Version-name matches do not prove ABI compatibility.")
                appendLine("Android system libraries may not be present in staging.")
                appendLine("No Minecraft library was loaded or modified.")
            }
        } catch (e: Exception) {
            "NEXORA STAGE 5G FAILED\n${e.javaClass.simpleName}: ${e.message}"
        }
    }

    // STAGE 5H
    fun verifyProviders(directory: File): String {
        return try {
            val target = File(directory, "libminecraftpe.so")

            require(target.isFile) {
                "libminecraftpe.so tidak ditemukan. Jalankan Stage 3."
            }

            val targetResult = analyzeFile(target)

            val systemLibraries = setOf(
                "libc.so",
                "libm.so",
                "libdl.so",
                "liblog.so",
                "libandroid.so",
                "libEGL.so",
                "libGLESv2.so",
                "libz.so"
            )

            val providerCache = mutableMapOf<String, Result?>()
            val providerErrors = mutableMapOf<String, String>()

            fun getProvider(name: String): Result? {
                if (providerCache.containsKey(name)) {
                    return providerCache[name]
                }

                val file = File(directory, name)

                if (!file.isFile || file.length() <= 0) {
                    providerCache[name] = null
                    return null
                }

                return try {
                    val result = analyzeFile(file)
                    providerCache[name] = result
                    result
                } catch (e: Exception) {
                    providerErrors[name] =
                        "${e.javaClass.simpleName}: ${e.message}"
                    providerCache[name] = null
                    null
                }
            }

            data class Verification(
                val requirement: VersionEntry,
                val status: String,
                val detail: String
            )

            val verifications = targetResult.neededVersions.map { required ->
                val dependency = required.source
                val providerFile = File(directory, dependency)

                when {
                    providerFile.isFile -> {
                        val provider = getProvider(dependency)

                        when {
                            provider == null -> Verification(
                                required,
                                "PROVIDER ANALYSIS FAILED",
                                providerErrors[dependency] ?: "Unknown error"
                            )

                            provider.fileName != dependency -> Verification(
                                required,
                                "PROVIDER MISMATCH",
                                "Unexpected provider filename"
                            )

                            provider.providedVersions.any {
                                it.name == required.name
                            } -> Verification(
                                required,
                                "EXACT PROVIDER MATCH",
                                dependency
                            )

                            else -> Verification(
                                required,
                                "VERSION NOT DEFINED",
                                "$dependency does not define ${required.name}"
                            )
                        }
                    }

                    dependency in systemLibraries -> Verification(
                        required,
                        "ANDROID SYSTEM PROVIDER",
                        "$dependency is external to staging; not statically verified"
                    )

                    else -> Verification(
                        required,
                        "DEPENDENCY NOT FOUND",
                        dependency
                    )
                }
            }

            val exact = verifications.count {
                it.status == "EXACT PROVIDER MATCH"
            }

            val system = verifications.count {
                it.status == "ANDROID SYSTEM PROVIDER"
            }

            val failed = verifications.count {
                it.status != "EXACT PROVIDER MATCH" &&
                it.status != "ANDROID SYSTEM PROVIDER"
            }

            buildString {
                appendLine("NEXORA STAGE 5H")
                appendLine("EXACT DEPENDENCY VERSION PROVIDER VERIFICATION")
                appendLine()
                appendLine("TARGET: ${target.name}")
                appendLine("REQUIREMENTS: ${verifications.size}")
                appendLine()
                appendLine("==============================")
                appendLine("VERIFICATION SUMMARY")
                appendLine("==============================")
                appendLine("Exact provider matches: $exact")
                appendLine("Android system providers: $system")
                appendLine("Unverified / failed: $failed")
                appendLine()
                appendLine("==============================")
                appendLine("DEPENDENCY VERIFICATION")
                appendLine("==============================")

                if (verifications.isEmpty()) {
                    appendLine("No GNU version requirements found.")
                }

                verifications.forEach {
                    appendLine()
                    appendLine("[${it.status}]")
                    appendLine("VERSION: ${it.requirement.name}")
                    appendLine("REQUIRED BY: ${it.requirement.source}")
                    appendLine("VERSION INDEX: ${it.requirement.index}")
                    appendLine("DETAIL: ${it.detail}")
                }

                appendLine()
                appendLine("==============================")
                appendLine("PROVIDER ANALYSIS ERRORS")
                appendLine("==============================")

                if (providerErrors.isEmpty()) {
                    appendLine("None")
                } else {
                    providerErrors.forEach { (name, error) ->
                        appendLine("$name: $error")
                    }
                }

                appendLine()
                appendLine("STAGE 5H FINISHED")
                appendLine()
                appendLine("Exact dependency filename and version-name verification only.")
                appendLine("Android system providers were not inspected.")
                appendLine("This does not prove ABI or runtime linker compatibility.")
                appendLine("No Minecraft library was loaded or modified.")
            }
        } catch (e: Exception) {
            "NEXORA STAGE 5H FAILED\n${e.javaClass.simpleName}: ${e.message}"
        }
    }
}
