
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
import java.util.zip.ZipFile

class MainActivity : Activity() {

    companion object {
        private const val MC_PACKAGE = "com.mojang.minecraftpe"
        private const val ARM64_PATH = "lib/arm64-v8a/"

        init {
            System.loadLibrary("nexora_core")
        }
    }

    private lateinit var output: TextView
    private lateinit var stageButton: Button
    private lateinit var elfButton: Button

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
            text = "BEDROCK HOST RUNTIME • STAGE 4A"
            textSize = 12f
            setTextColor(Color.rgb(130, 160, 210))
            setPadding(0, 4, 0, 18)
        }

        stageButton = Button(this).apply {
            text = "STAGE ARM64 LIBRARIES"
            isAllCaps = false
            setOnClickListener { startStaging() }
        }

        elfButton = Button(this).apply {
            text = "ANALYZE ELF LIBRARIES"
            isAllCaps = false
            setOnClickListener { startElfAnalysis() }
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
        root.addView(output)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(root, ViewGroup.LayoutParams(-1, -2))
        }

        setContentView(scroll)
        output.text = buildReport()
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
                                    apk,
                                    entry.name,
                                    name,
                                    entry.size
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
                appendLine("STAGING")
                appendLine("Belum dilakukan.")
                appendLine()
                appendLine("Tujuan:")
                appendLine(
                    File(filesDir, "nexora/staging/arm64-v8a").absolutePath
                )
                appendLine()
                appendLine("Tekan tombol STAGE ARM64 LIBRARIES untuk memulai.")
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

        val destination = File(
            filesDir,
            "nexora/staging/arm64-v8a"
        )

        val available = filesDir.usableSpace

        if (available < required + 20L * 1024L * 1024L) {
            return "RUANG PENYIMPANAN TIDAK CUKUP\n" +
                "Dibutuhkan: ${formatBytes(required)}\n" +
                "Tersedia: ${formatBytes(available)}"
        }

        if (!destination.exists() && !destination.mkdirs()) {
            error("Gagal membuat folder staging.")
        }

        val report = StringBuilder()
        report.appendLine("NEXORA STAGE 3")
        report.appendLine("Menyalin ${sources.size} library...")
        report.appendLine()

        var copied = 0
        var totalBytes = 0L

        for (source in sources) {
            val target = File(destination, source.name)
            val temporary = File(destination, "${source.name}.partial")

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
                report.appendLine()
                report.appendLine("Staging dihentikan.")
                return report.toString()
            }
        }

        val minecraftLib = File(destination, "libminecraftpe.so")

        report.appendLine()
        report.appendLine("STAGING SELESAI")
        report.appendLine("Berhasil: $copied/${sources.size}")
        report.appendLine("Total: ${formatBytes(totalBytes)}")
        report.appendLine(
            "libminecraftpe.so: " +
                if (minecraftLib.isFile && minecraftLib.length() > 0)
                    "TERSIMPAN" else "TIDAK ADA"
        )
        report.appendLine()
        report.appendLine("Lokasi:")
        report.appendLine(destination.absolutePath)
        report.appendLine()
        report.appendLine("Library hanya disalin dan diverifikasi.")
        report.appendLine("Belum dimuat atau dijalankan.")

        return report.toString()
    }

    private fun startElfAnalysis() {
        elfButton.isEnabled = false
        elfButton.text = "ANALYZING..."
        output.text = "NEXORA ELF ANALYZER\nMemeriksa library..."

        Thread {
            val result = try {
                analyzeMinecraftElf()
            } catch (e: Exception) {
                "ELF ANALYSIS FAILED\n" +
                    "${e.javaClass.simpleName}: ${e.message}"
            }

            runOnUiThread {
                output.text = result
                elfButton.isEnabled = true
                elfButton.text = "ANALYZE ELF LIBRARIES"
            }
        }.start()
    }

    private fun analyzeMinecraftElf(): String {
        val file = File(
            filesDir,
            "nexora/staging/arm64-v8a/libminecraftpe.so"
        )

        if (!file.isFile || file.length() < 64) {
            return "LIBRARY NOT FOUND\nJalankan Stage 3 terlebih dahulu."
        }

        RandomAccessFile(file, "r").use { raf ->

            val fileSize = raf.length()

            fun validRange(offset: Long, size: Long): Boolean {
                return offset >= 0 && size >= 0 &&
                    offset <= fileSize &&
                    size <= fileSize - offset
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
                return "INVALID ELF FILE"
            }

            raf.seek(4)
            val elfClass = raf.read()
            val encoding = raf.read()
            val machine = u16(18)

            if (elfClass != 2 || encoding != 1) {
                return "UNSUPPORTED ELF FORMAT\n" +
                    "ELF Class: $elfClass\n" +
                    "ELF Encoding: $encoding\n" +
                    "Expected: Class 2, Encoding 1"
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
            } ?: return "ELF VALID\nArchitecture: $arch\n" +
                "Dynamic section not found."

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
                return "ELF VALID\nArchitecture: $arch\n" +
                    "String table not found."
            }

            val stringFileOffset = segments.firstNotNullOfOrNull { segment ->
                if (segment.type == 1L &&
                    strtab >= segment.vaddr &&
                    strtab - segment.vaddr < segment.filesz
                ) {
                    segment.offset + (strtab - segment.vaddr)
                } else {
                    null
                }
            } ?: error("Cannot map ELF string table")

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

            return buildString {
                appendLine("NEXORA STAGE 4A")
                appendLine("ELF ANALYSIS COMPLETE")
                appendLine()
                appendLine("FILE: ${file.name}")
                appendLine("SIZE: ${formatBytes(file.length())}")
                appendLine("ELF CLASS: ELF64")
                appendLine("ENDIAN: Little-endian")
                appendLine("ARCHITECTURE: $arch")
                appendLine("MACHINE ID: $machine")
                appendLine()
                appendLine("SONAME: ${soname ?: "Not specified"}")
                appendLine()
                appendLine("DT_NEEDED DEPENDENCIES")
                appendLine("Total: ${dependencies.size}")
                appendLine()

                if (dependencies.isEmpty()) {
                    appendLine("No dependencies listed.")
                } else {
                    dependencies.forEach {
                        appendLine("• $it")
                    }
                }

                appendLine()
                appendLine("Library analyzed only.")
                appendLine("No native library was loaded.")
            }
        }
    }

    private fun formatBytes(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(
            java.util.Locale.US,
            "%.1f MB",
            mb
        )
    }

    private external fun nativeCoreStatus(): String
}
