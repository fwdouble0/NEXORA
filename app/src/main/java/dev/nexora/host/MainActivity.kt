
package dev.nexora.host

import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile

class MainActivity : Activity() {

    companion object {
        private const val MC_PACKAGE = "com.mojang.minecraftpe"
        private const val ARM64_PATH = "lib/arm64-v8a/"
    }

    private lateinit var output: TextView
    private lateinit var stageButton: Button
    private lateinit var hostButton: Button
    private lateinit var refreshButton: Button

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
            textSize = 32f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }

        val subtitle = TextView(this).apply {
            text = "BEDROCK HOST RUNTIME"
            textSize = 12f
            setTextColor(Color.rgb(130, 160, 210))
            setPadding(0, 4, 0, 24)
        }

        hostButton = makeButton("OPEN GAME HOST") {
            openGameHost()
        }

        stageButton = makeButton("STAGE ARM64 LIBRARIES") {
            startStaging()
        }

        refreshButton = makeButton("REFRESH STATUS") {
            output.text = buildReport()
        }

        val section = TextView(this).apply {
            text = "RUNTIME STATUS"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(130, 160, 210))
            setPadding(0, 20, 0, 10)
        }

        output = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.rgb(220, 225, 235))
            setTextIsSelectable(true)
            setLineSpacing(5f, 1f)
        }

        root.addView(title)
        root.addView(subtitle)
        root.addView(hostButton)
        root.addView(stageButton)
        root.addView(refreshButton)
        root.addView(section)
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

    private fun openGameHost() {
        try {
            startActivity(
                Intent(this, GameBootActivity::class.java)
            )
        } catch (e: Exception) {
            output.text =
                "GAGAL MEMBUKA GAME HOST\n" +
                "${e.javaClass.simpleName}: ${e.message}"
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
                                    apk = apk,
                                    entry = entry.name,
                                    name = name,
                                    size = entry.size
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
                ?: return "MINECRAFT BEDROCK TIDAK DITEMUKAN."

            val sources = scanLibraries()

            val staged = stagingDir.listFiles()
                ?.filter {
                    it.isFile &&
                    it.extension == "so" &&
                    it.length() > 0
                }
                ?: emptyList()

            val minecraftLibrary =
                File(stagingDir, "libminecraftpe.so")

            buildString {
                appendLine("NEXORA RUNTIME")
                appendLine("==============================")
                appendLine()
                appendLine("MINECRAFT: INSTALLED")
                appendLine("PACKAGE: $MC_PACKAGE")
                appendLine("APK SPLITS: ${getApkPaths(info).size}")
                appendLine("AVAILABLE ARM64 LIBRARIES: ${sources.size}")
                appendLine()
                appendLine("STAGING STATUS")
                appendLine("LIBRARIES STAGED: ${staged.size}")
                appendLine(
                    "MINECRAFT CORE: " +
                        if (minecraftLibrary.isFile)
                            "AVAILABLE"
                        else
                            "NOT STAGED"
                )
                appendLine()
                appendLine("STAGING DIRECTORY:")
                appendLine(stagingDir.absolutePath)
                appendLine()
                appendLine("HOST STATUS")
                appendLine("Game host foundation: Added")
                appendLine("Native Minecraft hosting: Pending")
                appendLine("Frame pacing: Pending")
            }
        } catch (e: Exception) {
            "STATUS CHECK FAILED\n" +
                "${e.javaClass.simpleName}: ${e.message}"
        }
    }

    private fun startStaging() {
        stageButton.isEnabled = false
        stageButton.text = "STAGING..."
        output.text = "NEXORA\nPreparing ARM64 libraries..."

        Thread {
            val result = try {
                stageLibraries()
            } catch (e: Exception) {
                "STAGING FAILED\n" +
                    "${e.javaClass.simpleName}: ${e.message}"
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

        report.appendLine("NEXORA LIBRARY STAGING")
        report.appendLine("==============================")
        report.appendLine("Total library: ${sources.size}")
        report.appendLine()

        var copied = 0
        var totalBytes = 0L

        for (source in sources) {
            val target = File(stagingDir, source.name)
            val temporary = File(
                stagingDir,
                "${source.name}.partial"
            )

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
        report.appendLine("Library berhasil disalin.")
        report.appendLine("Belum dimuat atau dijalankan.")

        return report.toString()
    }

    private fun formatBytes(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(
            java.util.Locale.US,
            "%.1f MB",
            mb
        )
    }
}
