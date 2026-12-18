
package dev.nexora.host

import android.app.Activity
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.ArrayDeque
import java.util.zip.ZipFile

class MainActivity : Activity() {

    companion object {
        private const val MC_PACKAGE = "com.mojang.minecraftpe"
        private const val ARM64_PATH = "lib/arm64-v8a/"

        private val ANDROID_SYSTEM_LIBS = setOf(
            "libGLESv2.so", "libEGL.so", "liblog.so",
            "libdl.so", "libandroid.so", "libm.so",
            "libc.so", "libz.so"
        )

        init {
            System.loadLibrary("nexora_core")
        }
    }

    private lateinit var output: TextView
    private lateinit var stageButton: Button
    private lateinit var elfButton: Button
    private lateinit var resolverButton: Button
    private lateinit var recursiveButton: Button
    private lateinit var runtimeButton: Button
    private lateinit var stage5bButton: Button
    private lateinit var stage5cButton: Button
    private lateinit var stage5dButton: Button
    private lateinit var stage5eButton: Button
    private lateinit var stage5fButton: Button
    private lateinit var stage5gButton: Button
    private lateinit var stage5hButton: Button
    private lateinit var stage5iButton: Button

    private val stagingDir: File
        get() = File(filesDir, "nexora/staging/arm64-v8a")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 34, 24, 24)
            setBackgroundColor(Color.rgb(12, 14, 22))
        }

        val title = TextView(this).apply {
            text = "NEXORA"
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }

        val subtitle = TextView(this).apply {
            text = "BEDROCK HOST RUNTIME • STAGE 5I"
            textSize = 12f
            setTextColor(Color.rgb(130, 160, 210))
            setPadding(0, 4, 0, 18)
        }

        stageButton = makeButton("STAGE ARM64 LIBRARIES") {
            startStaging()
        }

        elfButton = makeButton("ANALYZE ELF LIBRARIES") {
            startElfAnalysis()
        }

        resolverButton = makeButton("RESOLVE DEPENDENCIES") {
            startDependencyResolver()
        }

        recursiveButton = makeButton("RECURSIVE DEPENDENCY SCAN") {
            startRecursiveResolver()
        }

        runtimeButton = makeButton("STAGE 5A - RUNTIME LINKER TEST") {
            startRuntimeLinkerTest()
        }

        stage5bButton = makeButton("STAGE 5B - STAGED LIBRARY LINKER TEST") {
            startStage5B()
        }

        stage5cButton = makeButton("STAGE 5C - ELF SYMBOL ANALYSIS") {
            startStage5C()
        }

        stage5dButton = makeButton("STAGE 5D - SYMBOL COMPATIBILITY") {
            startStage5D()
        }

        stage5eButton = makeButton("STAGE 5E - SYSTEM SYMBOL CHECK") {
            startStage5E()
        }

        stage5fButton = makeButton("STAGE 5F - TLS SYMBOL INVESTIGATION") {
            startStage5F()
        }

        stage5gButton = makeButton("STAGE 5G - ELF VERSION ANALYSIS") {
            startStage5G()
        }

        stage5hButton = makeButton("STAGE 5H - EXACT PROVIDER VERIFICATION") {
            startStage5H()
        }

        stage5iButton = makeButton("STAGE 5I - ARM64 RELOCATION ANALYSIS") {
            startStage5I()
        }

        output = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.rgb(220, 225, 235))
            setTextIsSelectable(true)
            setLineSpacing(5f, 1f)
        }

        root.addView(title)
        root.addView(subtitle)
        root.addView(stageButton)
        root.addView(elfButton)
        root.addView(resolverButton)
        root.addView(recursiveButton)
        root.addView(runtimeButton)
        root.addView(stage5bButton)
        root.addView(stage5cButton)
        root.addView(stage5dButton)
        root.addView(stage5eButton)
        root.addView(stage5fButton)
        root.addView(stage5gButton)
        root.addView(stage5hButton)
        root.addView(stage5iButton)
        root.addView(output)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(root, ViewGroup.LayoutParams(-1, -2))
        }

        setContentView(scroll)
        output.text = buildReport()
    }

    private fun makeButton(
        label: String,
        action: () -> Unit
    ): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { action() }
        }
    }

    private fun getMinecraftInfo(): ApplicationInfo? {
        return try {
            @Suppress("DEPRECATION")
            packageManager.getApplicationInfo(MC_PACKAGE, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    private fun getApkPaths(info: ApplicationInfo): List<String> {
        return buildList {
            add(info.sourceDir)
            info.splitSourceDirs?.forEach { add(it) }
        }.distinct()
    }

    private data class LibrarySource(
        val apk: File,
        val entry: String,
        val name: String,
        val size: Long
    )

    private fun scanLibraries(): List<LibrarySource> {
        val info = getMinecraftInfo()
            ?: error("Minecraft Bedrock tidak ditemukan.")

        val sources = mutableListOf<LibrarySource>()

        for (path in getApkPaths(info)) {
            val apk = File(path)

            ZipFile(apk).use { zip ->
                val entries = zip.entries()

                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()

                    if (!entry.isDirectory &&
                        entry.name.startsWith(ARM64_PATH) &&
                        entry.name.endsWith(".so")
                    ) {
                        val name = entry.name.removePrefix(ARM64_PATH)

                        if (name.isNotBlank() && !name.contains("/")) {
                            sources.add(
                                LibrarySource(
                                    apk, entry.name, name, entry.size
                                )
                            )
                        }
                    }
                }
            }
        }

        return sources
    }

    private fun buildReport(): String {
        return try {
            val info = getMinecraftInfo()
                ?: return "Minecraft Bedrock tidak ditemukan."

            val sources = scanLibraries()

            buildString {
                appendLine("STATUS: MINECRAFT TERDETEKSI")
                appendLine("APK: ${getApkPaths(info).size}")
                appendLine("ARM64 libraries: ${sources.size}")
                appendLine()

                sources.forEach {
                    appendLine("• ${it.name}")
                }

                appendLine()
                appendLine(
                    "libminecraftpe.so: " +
                        if (sources.any { it.name == "libminecraftpe.so" })
                            "DITEMUKAN" else "TIDAK DITEMUKAN"
                )

                appendLine()
                appendLine("Staging folder:")
                appendLine(stagingDir.absolutePath)
            }
        } catch (e: Exception) {
            "Gagal memeriksa APK:\n${e.javaClass.simpleName}: ${e.message}"
        }
    }

    private fun startStaging() {
        stageButton.isEnabled = false
        stageButton.text = "STAGING..."
        output.text = "Menyiapkan library Minecraft..."

        Thread {
            val result = try {
                stageLibraries()
            } catch (e: Exception) {
                "STAGING GAGAL\n${e.javaClass.simpleName}: ${e.message}"
            }

            runOnUiThread {
                output.text = result
                stageButton.isEnabled = true
                stageButton.text = "STAGE ARM64 LIBRARIES"
            }
        }.start()
    }

    private fun stageLibraries(): String {
        val sources = scanLibraries()

        if (sources.isEmpty()) {
            return "Tidak ada library ARM64 ditemukan."
        }

        val duplicates = sources
            .groupBy { it.name }
            .filterValues { it.size > 1 }

        if (duplicates.isNotEmpty()) {
            return "STAGING DIBATALKAN\nLibrary duplikat: " +
                duplicates.keys.joinToString()
        }

        val required = sources.sumOf {
            if (it.size > 0) it.size else 0L
        }

        val available = filesDir.usableSpace

        if (available < required + 20L * 1024L * 1024L) {
            return "RUANG PENYIMPANAN TIDAK CUKUP\n" +
                "Dibutuhkan: ${formatBytes(required)}\n" +
                "Tersedia: ${formatBytes(available)}"
        }

        if (!stagingDir.exists() && !stagingDir.mkdirs()) {
            error("Gagal membuat folder staging.")
        }

        val report = StringBuilder()
        report.appendLine("NEXORA STAGE 3")
        report.appendLine("Menyalin ${sources.size} library...")
        report.appendLine()

        var copied = 0
        var totalBytes = 0L

        for (source in sources) {
            val target = File(stagingDir, source.name)
            val temporary = File(stagingDir, "${source.name}.partial")

            try {
                ZipFile(source.apk).use { zip ->
                    val entry = zip.getEntry(source.entry)
                        ?: error("Entry tidak ditemukan: ${source.entry}")

                    zip.getInputStream(entry).use { input ->
                        FileOutputStream(temporary).use { output ->
                            input.copyTo(output)
                            output.fd.sync()
                        }
                    }
                }

                if (source.size >= 0 &&
                    temporary.length() != source.size
                ) {
                    temporary.delete()
                    error("Ukuran file tidak cocok.")
                }

                if (target.exists() && !target.delete()) {
                    temporary.delete()
                    error("Gagal mengganti ${source.name}")
                }

                if (!temporary.renameTo(target)) {
                    temporary.delete()
                    error("Gagal menyimpan ${source.name}")
                }

                copied++
                totalBytes += target.length()

                report.appendLine(
                    "OK: ${source.name} (${formatBytes(target.length())})"
                )
            } catch (e: Exception) {
                temporary.delete()
                report.appendLine()
                report.appendLine("GAGAL: ${source.name}")
                report.appendLine(e.message ?: "Unknown error")
                report.appendLine("Staging dihentikan.")
                return report.toString()
            }
        }

        report.appendLine()
        report.appendLine("STAGING SELESAI")
        report.appendLine("Berhasil: $copied/${sources.size}")
        report.appendLine("Total: ${formatBytes(totalBytes)}")
        report.appendLine()
        report.appendLine("Lokasi:")
        report.appendLine(stagingDir.absolutePath)
        report.appendLine()
        report.appendLine("Library disalin dan diverifikasi.")
        report.appendLine("Belum dimuat atau dijalankan.")

        return report.toString()
    }

    private data class ElfReport(
        val architecture: String,
        val machine: Long,
        val soname: String?,
        val dependencies: List<String>
    )

    private fun readElf(file: File): ElfReport {
        if (!file.isFile || file.length() < 64) {
            error("Library tidak ditemukan atau terlalu kecil: ${file.name}")
        }

        RandomAccessFile(file, "r").use { raf ->

            val fileSize = raf.length()

            fun validRange(offset: Long, size: Long): Boolean {
                return offset >= 0 && size >= 0 &&
                    offset <= fileSize && size <= fileSize - offset
            }

            fun u16(offset: Long): Long {
                if (!validRange(offset, 2)) error("ELF truncated")
                raf.seek(offset)
                val a = raf.read()
                val b = raf.read()
                if (a < 0 || b < 0) error("ELF truncated")
                return (a or (b shl 8)).toLong()
            }

            fun u32(offset: Long): Long {
                if (!validRange(offset, 4)) error("ELF truncated")
                raf.seek(offset)
                var value = 0L
                repeat(4) { i ->
                    val b = raf.read()
                    if (b < 0) error("ELF truncated")
                    value = value or (b.toLong() shl (i * 8))
                }
                return value
            }

            fun u64(offset: Long): Long {
                if (!validRange(offset, 8)) error("ELF truncated")
                raf.seek(offset)
                var value = 0L
                repeat(8) { i ->
                    val b = raf.read()
                    if (b < 0) error("ELF truncated")
                    value = value or (b.toLong() shl (i * 8))
                }
                return value
            }

            raf.seek(0)
            val magic = ByteArray(4)
            raf.readFully(magic)

            if (!magic.contentEquals(
                    byteArrayOf(0x7F, 0x45, 0x4C, 0x46)
                )
            ) {
                error("Invalid ELF file: ${file.name}")
            }

            raf.seek(4)
            val elfClass = raf.read()
            val encoding = raf.read()
            val machine = u16(18)

            if (elfClass != 2 || encoding != 1) {
                error("Unsupported ELF format: ${file.name}")
            }

            val arch = when (machine) {
                183L -> "AArch64 (ARM64)"
                62L -> "x86_64"
                3L -> "x86"
                40L -> "ARM"
                else -> "Unknown ($machine)"
            }

            val phoff = u64(32)
            val phentsize = u16(54)
            val phnum = u16(56)

            if (phentsize < 56 || phnum > 4096) {
                error("Invalid program header table")
            }

            if (!validRange(phoff, phentsize * phnum)) {
                error("Program header outside file")
            }

            data class Segment(
                val type: Long,
                val offset: Long,
                val vaddr: Long,
                val filesz: Long
            )

            val segments = mutableListOf<Segment>()

            repeat(phnum.toInt()) { i ->
                val base = phoff + i.toLong() * phentsize
                val type = u32(base)
                val offset = u64(base + 8)
                val vaddr = u64(base + 16)
                val filesz = u64(base + 32)

                if (!validRange(offset, filesz)) {
                    error("Invalid ELF segment")
                }

                segments.add(Segment(type, offset, vaddr, filesz))
            }

            val dynamic = segments.firstOrNull {
                it.type == 2L
            } ?: error("Dynamic section not found")

            var strtab = -1L
            var strsz = 0L
            val neededOffsets = mutableListOf<Long>()
            var sonameOffset: Long? = null

            var pos = 0L

            while (pos + 16 <= dynamic.filesz) {
                val entry = dynamic.offset + pos
                val tag = u64(entry)
                val value = u64(entry + 8)

                when (tag) {
                    0L -> break
                    1L -> neededOffsets.add(value)
                    5L -> strtab = value
                    10L -> strsz = value
                    14L -> sonameOffset = value
                }

                pos += 16
            }

            if (strtab < 0 || strsz <= 0 || strsz > fileSize) {
                error("ELF string table not found: ${file.name}")
            }

            val stringFileOffset =
                segments.firstNotNullOfOrNull { segment ->
                    if (segment.type == 1L &&
                        strtab >= segment.vaddr &&
                        strtab - segment.vaddr < segment.filesz
                    ) {
                        segment.offset + (strtab - segment.vaddr)
                    } else {
                        null
                    }
                } ?: error("Cannot map ELF string table: ${file.name}")

            if (!validRange(stringFileOffset, strsz)) {
                error("Invalid string table range")
            }

            fun readString(index: Long): String {
                if (index < 0 || index >= strsz) {
                    error("Invalid string index")
                }

                val start = stringFileOffset + index
                val maxLength = minOf(4096L, strsz - index)

                raf.seek(start)
                val bytes = java.io.ByteArrayOutputStream()

                for (i in 0 until maxLength) {
                    val b = raf.read()
                    if (b < 0 || b == 0) break
                    bytes.write(b)
                }

                return bytes.toByteArray().toString(Charsets.UTF_8)
            }

            val dependencies = neededOffsets.map { readString(it) }
            val soname = sonameOffset?.let { readString(it) }

            return ElfReport(
                architecture = arch,
                machine = machine,
                soname = soname,
                dependencies = dependencies
            )
        }
    }

    private fun startElfAnalysis() {
        elfButton.isEnabled = false
        elfButton.text = "ANALYZING..."
        output.text = "NEXORA ELF ANALYZER\nMemeriksa library..."

        Thread {
            val result = try {
                val file = File(stagingDir, "libminecraftpe.so")
                val elf = readElf(file)

                buildString {
                    appendLine("NEXORA STAGE 4A")
                    appendLine("ELF ANALYSIS COMPLETE")
                    appendLine()
                    appendLine("FILE: ${file.name}")
                    appendLine("SIZE: ${formatBytes(file.length())}")
                    appendLine("ARCHITECTURE: ${elf.architecture}")
                    appendLine("MACHINE ID: ${elf.machine}")
                    appendLine("SONAME: ${elf.soname ?: "Not specified"}")
                    appendLine()
                    appendLine("DT_NEEDED DEPENDENCIES")
                    appendLine("Total: ${elf.dependencies.size}")
                    appendLine()
                    elf.dependencies.forEach { appendLine("• $it") }
                    appendLine()
                    appendLine("Library analyzed only.")
                    appendLine("No native library was loaded.")
                }
            } catch (e: Exception) {
                "ELF ANALYSIS FAILED\n${e.javaClass.simpleName}: ${e.message}"
            }

            runOnUiThread {
                output.text = result
                elfButton.isEnabled = true
                elfButton.text = "ANALYZE ELF LIBRARIES"
            }
        }.start()
    }

    private fun startDependencyResolver() {
        resolverButton.isEnabled = false
        resolverButton.text = "RESOLVING..."
        output.text = "NEXORA STAGE 4B\nMemetakan dependency..."

        Thread {
            val result = try {
                resolveDependencies()
            } catch (e: Exception) {
                "DEPENDENCY RESOLVER FAILED\n${e.javaClass.simpleName}: ${e.message}"
            }

            runOnUiThread {
                output.text = result
                resolverButton.isEnabled = true
                resolverButton.text = "RESOLVE DEPENDENCIES"
            }
        }.start()
    }

    private fun resolveDependencies(): String {
        val minecraftLib = File(stagingDir, "libminecraftpe.so")

        if (!minecraftLib.isFile) {
            return "LIBRARY NOT FOUND\nJalankan Stage 3 terlebih dahulu."
        }

        val elf = readElf(minecraftLib)

        if (elf.machine != 183L) {
            return "ARCHITECTURE MISMATCH\nExpected ARM64\nDetected ${elf.architecture}"
        }

        val stagedLibraries = stagingDir.listFiles()
            ?.filter { it.isFile && it.extension == "so" && it.length() > 0 }
            ?.map { it.name }
            ?.toSet() ?: emptySet()

        val found = mutableListOf<String>()
        val system = mutableListOf<String>()
        val missing = mutableListOf<String>()

        for (dependency in elf.dependencies.distinct()) {
            when {
                dependency in stagedLibraries -> found.add(dependency)
                dependency in ANDROID_SYSTEM_LIBS -> system.add(dependency)
                else -> missing.add(dependency)
            }
        }

        val total = elf.dependencies.distinct().size
        val resolved = found.size + system.size

        return buildString {
            appendLine("NEXORA STAGE 4B")
            appendLine("DEPENDENCY RESOLUTION COMPLETE")
            appendLine()
            appendLine("TARGET: libminecraftpe.so")
            appendLine("ARCHITECTURE: ${elf.architecture}")
            appendLine("TOTAL DEPENDENCIES: $total")
            appendLine()
            appendLine("STAGED LIBRARIES: ${found.size}")
            found.forEach { appendLine("[FOUND] $it") }
            appendLine()
            appendLine("ANDROID SYSTEM LIBRARIES: ${system.size}")
            system.forEach { appendLine("[ANDROID SYSTEM] $it") }
            appendLine()
            appendLine("MISSING LIBRARIES: ${missing.size}")
            missing.forEach { appendLine("[MISSING] $it") }
            appendLine()
            appendLine("Resolved: $resolved/$total")
            appendLine(
                "STATIC DEPENDENCY CHECK: " +
                    if (missing.isEmpty()) "COMPLETE" else "INCOMPLETE"
            )
            appendLine()
            appendLine("Static check only.")
            appendLine("No native library was loaded.")
            appendLine("Minecraft has not been launched.")
        }
    }

    private data class DependencyEdge(
        val from: String,
        val to: String,
        val status: String
    )

    private data class RecursiveResult(
        val scanned: List<String>,
        val staged: List<String>,
        val system: List<String>,
        val missing: List<String>,
        val errors: List<String>,
        val edges: List<DependencyEdge>
    )

    private fun recursiveDependencyScan(): RecursiveResult {
        val rootName = "libminecraftpe.so"
        val rootFile = File(stagingDir, rootName)

        if (!rootFile.isFile) {
            error("libminecraftpe.so tidak ditemukan. Jalankan Stage 3.")
        }

        val stagedFiles = stagingDir.listFiles()
            ?.filter { it.isFile && it.extension == "so" && it.length() > 0 }
            ?.associateBy { it.name } ?: emptyMap()

        val scanned = linkedSetOf<String>()
        val staged = linkedSetOf<String>()
        val system = linkedSetOf<String>()
        val missing = linkedSetOf<String>()
        val errors = mutableListOf<String>()
        val edges = mutableListOf<DependencyEdge>()

        val queue = ArrayDeque<String>()
        queue.add(rootName)

        while (queue.isNotEmpty()) {
            val currentName = queue.removeFirst()
            if (!scanned.add(currentName)) continue

            val currentFile = stagedFiles[currentName]
                ?: if (currentName == rootName) rootFile else null

            if (currentFile == null) {
                missing.add(currentName)
                continue
            }

            val report = try {
                readElf(currentFile)
            } catch (e: Exception) {
                errors.add("$currentName: ${e.javaClass.simpleName}: ${e.message}")
                continue
            }

            if (report.machine != 183L) {
                errors.add("$currentName: architecture mismatch (${report.architecture})")
                continue
            }

            for (dependency in report.dependencies.distinct()) {
                when {
                    dependency in stagedFiles -> {
                        staged.add(dependency)
                        edges.add(DependencyEdge(currentName, dependency, "FOUND"))
                        if (dependency !in scanned) queue.add(dependency)
                    }
                    dependency in ANDROID_SYSTEM_LIBS -> {
                        system.add(dependency)
                        edges.add(DependencyEdge(currentName, dependency, "ANDROID SYSTEM"))
                    }
                    else -> {
                        missing.add(dependency)
                        edges.add(DependencyEdge(currentName, dependency, "UNRESOLVED"))
                    }
                }
            }
        }

        return RecursiveResult(
            scanned.toList(), staged.toList(), system.toList(),
            missing.toList(), errors, edges
        )
    }

    private fun startRecursiveResolver() {
        recursiveButton.isEnabled = false
        recursiveButton.text = "SCANNING..."
        output.text = "NEXORA STAGE 4C\nMenelusuri dependency bertingkat..."

        Thread {
            val result = try {
                buildRecursiveReport(recursiveDependencyScan())
            } catch (e: Exception) {
                "STAGE 4C FAILED\n${e.javaClass.simpleName}: ${e.message}"
            }

            runOnUiThread {
                output.text = result
                recursiveButton.isEnabled = true
                recursiveButton.text = "RECURSIVE DEPENDENCY SCAN"
            }
        }.start()
    }

    private fun buildRecursiveReport(result: RecursiveResult): String {
        val totalEdges = result.edges.size
        val resolvedEdges = result.edges.count {
            it.status == "FOUND" || it.status == "ANDROID SYSTEM"
        }

        return buildString {
            appendLine("NEXORA STAGE 4C")
            appendLine("RECURSIVE DEPENDENCY SCAN COMPLETE")
            appendLine()
            appendLine("TARGET: libminecraftpe.so")
            appendLine("ARCHITECTURE: AArch64 (ARM64)")
            appendLine()
            appendLine("SCANNED LIBRARIES: ${result.scanned.size}")
            result.scanned.forEach { appendLine("[SCANNED] $it") }
            appendLine()
            appendLine("STAGED DEPENDENCIES: ${result.staged.size}")
            result.staged.forEach { appendLine("[FOUND] $it") }
            appendLine()
            appendLine("ANDROID SYSTEM DEPENDENCIES: ${result.system.size}")
            result.system.forEach { appendLine("[ANDROID SYSTEM] $it") }
            appendLine()
            appendLine("UNRESOLVED DEPENDENCIES: ${result.missing.size}")
            if (result.missing.isEmpty()) appendLine("None")
            else result.missing.forEach { appendLine("[UNRESOLVED] $it") }
            appendLine()
            appendLine("DEPENDENCY GRAPH: $totalEdges edges")
            result.edges.forEach {
                appendLine("${it.from} -> ${it.to} [${it.status}]")
            }
            appendLine()
            appendLine("ANALYSIS ERRORS: ${result.errors.size}")
            if (result.errors.isEmpty()) appendLine("None")
            else result.errors.forEach { appendLine("[ERROR] $it") }
            appendLine()
            appendLine("SUMMARY")
            appendLine("Scanned libraries: ${result.scanned.size}")
            appendLine("Staged dependencies: ${result.staged.size}")
            appendLine("System dependencies: ${result.system.size}")
            appendLine("Unresolved dependencies: ${result.missing.size}")
            appendLine("Resolved edges: $resolvedEdges/$totalEdges")
            appendLine("Analysis errors: ${result.errors.size}")
            appendLine()
            appendLine(
                if (result.missing.isEmpty() && result.errors.isEmpty())
                    "RECURSIVE STATIC SCAN: COMPLETE"
                else "RECURSIVE STATIC SCAN: NEEDS REVIEW"
            )
            appendLine()
            appendLine("Static ELF dependency analysis only.")
            appendLine("Android linker namespace access is not verified.")
            appendLine("No native library was loaded.")
            appendLine("Minecraft has not been launched.")
        }
    }

    private fun startRuntimeLinkerTest() {
        runtimeButton.isEnabled = false
        runtimeButton.text = "TESTING LINKER..."
        output.text = "NEXORA STAGE 5A\nANDROID RUNTIME LINKER TEST..."

        Thread {
            val result = try {
                nativeCoreStatus()
            } catch (e: Exception) {
                "NEXORA STAGE 5A FAILED\n${e.javaClass.simpleName}: ${e.message}"
            }

            runOnUiThread {
                output.text = result
                runtimeButton.isEnabled = true
                runtimeButton.text = "STAGE 5A - RUNTIME LINKER TEST"
            }
        }.start()
    }

    private fun startStage5B() {
        stage5bButton.isEnabled = false
        stage5bButton.text = "TESTING STAGED LIBRARY..."

        Thread {
            val result = try {
                val library = File(stagingDir, "libc++_shared.so")

                if (!library.isFile || library.length() <= 0) {
                    error("libc++_shared.so tidak ditemukan. Jalankan Stage 3.")
                }

                val elf = readElf(library)

                if (elf.machine != 183L) {
                    error("Architecture mismatch: ${elf.architecture}")
                }

                val stagedNames = stagingDir.listFiles()
                    ?.filter { it.isFile && it.extension == "so" }
                    ?.map { it.name }
                    ?.toSet() ?: emptySet()

                val missing = elf.dependencies.distinct().filter {
                    it !in stagedNames && it !in ANDROID_SYSTEM_LIBS
                }

                if (missing.isNotEmpty()) {
                    error("Dependency belum terpetakan: ${missing.joinToString()}")
                }

                nativeStage5B(library.absolutePath)
            } catch (e: Exception) {
                "NEXORA STAGE 5B FAILED\n${e.javaClass.simpleName}: ${e.message}"
            }

            runOnUiThread {
                output.text = result
                stage5bButton.isEnabled = true
                stage5bButton.text = "STAGE 5B - STAGED LIBRARY LINKER TEST"
            }
        }.start()
    }

    private fun startStage5C() {
        stage5cButton.isEnabled = false
        stage5cButton.text = "ANALYZING SYMBOLS..."

        Thread {
            val result = try {
                val minecraft = File(stagingDir, "libminecraftpe.so")
                val cpp = File(stagingDir, "libc++_shared.so")

                if (!minecraft.isFile || !cpp.isFile) {
                    error("Library belum tersedia. Jalankan Stage 3.")
                }

                val minecraftResult = ElfSymbolAnalyzer.analyze(minecraft)
                val cppResult = ElfSymbolAnalyzer.analyze(cpp)

                buildString {
                    appendLine("NEXORA STAGE 5C")
                    appendLine("ELF SYMBOL ANALYSIS")
                    appendLine()
                    appendLine("================================")
                    appendLine("MINECRAFT NATIVE LIBRARY")
                    appendLine("================================")
                    appendLine(minecraftResult)
                    appendLine()
                    appendLine("================================")
                    appendLine("C++ RUNTIME LIBRARY")
                    appendLine("================================")
                    appendLine(cppResult)
                    appendLine()
                    appendLine("STAGE 5C FINISHED")
                    appendLine("Static symbol inspection only.")
                    appendLine("No Minecraft library was loaded.")
                    appendLine("No symbols were modified.")
                }
            } catch (e: Exception) {
                "NEXORA STAGE 5C FAILED\n${e.javaClass.simpleName}: ${e.message}"
            }

            runOnUiThread {
                output.text = result
                stage5cButton.isEnabled = true
                stage5cButton.text = "STAGE 5C - ELF SYMBOL ANALYSIS"
            }
        }.start()
    }

    private fun startStage5D() {
        stage5dButton.isEnabled = false
        stage5dButton.text = "CHECKING SYMBOLS..."

        Thread {
            val result = try {
                SymbolCompatibilityAnalyzer.analyze(stagingDir)
            } catch (e: Exception) {
                "NEXORA STAGE 5D FAILED\n${e.javaClass.simpleName}: ${e.message}"
            }

            runOnUiThread {
                output.text = result
                stage5dButton.isEnabled = true
                stage5dButton.text = "STAGE 5D - SYMBOL COMPATIBILITY"
            }
        }.start()
    }

    private fun startStage5E() {
        stage5eButton.isEnabled = false
        stage5eButton.text = "CHECKING SYSTEM SYMBOLS..."
        output.text = "NEXORA STAGE 5E\nPreparing symbol verification..."

        Thread {
            val result = try {
                val symbols =
                    SymbolCompatibilityAnalyzer.getUnmatchedSymbols(stagingDir)

                if (symbols.isEmpty()) {
                    "STAGE 5E CANCELLED\nNo unmatched symbols to check."
                } else {
                    nativeSystemSymbolCheck(symbols.toTypedArray())
                }
            } catch (e: Exception) {
                "NEXORA STAGE 5E FAILED\n" +
                    "${e.javaClass.simpleName}: ${e.message}"
            }

            runOnUiThread {
                output.text = result
                stage5eButton.isEnabled = true
                stage5eButton.text = "STAGE 5E - SYSTEM SYMBOL CHECK"
            }
        }.start()
    }

    private fun startStage5F() {
        stage5fButton.isEnabled = false
        stage5fButton.text = "INVESTIGATING TLS..."
        output.text = "NEXORA STAGE 5F\nAnalyzing TLS symbols and relocations..."

        Thread {
            val result = try {
                SymbolCompatibilityAnalyzer.analyzeStage5F(stagingDir)
            } catch (e: Exception) {
                "NEXORA STAGE 5F FAILED\n" +
                    "${e.javaClass.simpleName}: ${e.message}"
            }

            runOnUiThread {
                output.text = result
                stage5fButton.isEnabled = true
                stage5fButton.text = "STAGE 5F - TLS SYMBOL INVESTIGATION"
            }
        }.start()
    }

    private fun startStage5G() {
        stage5gButton.isEnabled = false
        stage5gButton.text = "ANALYZING VERSIONS..."
        output.text = "NEXORA STAGE 5G\nAnalyzing GNU ELF version metadata..."

        Thread {
            val result = try {
                ElfVersionAnalyzer.analyze(stagingDir)
            } catch (e: Exception) {
                "NEXORA STAGE 5G FAILED\n" +
                    "${e.javaClass.simpleName}: ${e.message}"
            }

            runOnUiThread {
                output.text = result
                stage5gButton.isEnabled = true
                stage5gButton.text = "STAGE 5G - ELF VERSION ANALYSIS"
            }
        }.start()
    }

    private fun startStage5H() {
        stage5hButton.isEnabled = false
        stage5hButton.text = "VERIFYING PROVIDERS..."
        output.text = "NEXORA STAGE 5H\nChecking exact dependency providers..."

        Thread {
            val result = try {
                ElfVersionAnalyzer.verifyProviders(stagingDir)
            } catch (e: Exception) {
                "NEXORA STAGE 5H FAILED\n" +
                    "${e.javaClass.simpleName}: ${e.message}"
            }

            runOnUiThread {
                output.text = result
                stage5hButton.isEnabled = true
                stage5hButton.text =
                    "STAGE 5H - EXACT PROVIDER VERIFICATION"
            }
        }.start()
    }

    // STAGE 5I - ARM64 RELOCATION ANALYSIS
    private fun startStage5I() {
        stage5iButton.isEnabled = false
        stage5iButton.text = "ANALYZING RELOCATIONS..."
        output.text =
            "NEXORA STAGE 5I\n" +
            "ARM64 relocation analysis running...\n" +
            "Large libraries may take some time."

        Thread {
            val result = try {
                ElfSymbolAnalyzer.analyzeRelocations(stagingDir)
            } catch (e: Exception) {
                "NEXORA STAGE 5I FAILED\n" +
                    "${e.javaClass.simpleName}: ${e.message}"
            }

            runOnUiThread {
                output.text = result
                stage5iButton.isEnabled = true
                stage5iButton.text =
                    "STAGE 5I - ARM64 RELOCATION ANALYSIS"
            }
        }.start()
    }

    private fun formatBytes(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(java.util.Locale.US, "%.1f MB", mb)
    }

    private external fun nativeCoreStatus(): String

    private external fun nativeStage5B(
        libraryPath: String
    ): String

    private external fun nativeSystemSymbolCheck(
        symbols: Array<String>
    ): String
}
