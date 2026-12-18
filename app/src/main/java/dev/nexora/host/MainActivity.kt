package dev.nexora.host

import android.app.Activity
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.util.zip.ZipFile

class MainActivity : Activity() {

    companion object {
        private const val MINECRAFT_PACKAGE = "com.mojang.minecraftpe"

        init {
            System.loadLibrary("nexora_core")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 38, 24, 24)
            setBackgroundColor(Color.rgb(12, 14, 22))
        }

        val title = TextView(this).apply {
            text = "NEXORA"
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }

        val subtitle = TextView(this).apply {
            text = "BEDROCK HOST RUNTIME  •  STAGE 2"
            textSize = 12f
            setTextColor(Color.rgb(130, 160, 210))
            setPadding(0, 4, 0, 22)
        }

        val output = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.rgb(220, 225, 235))
            setTextIsSelectable(true)
            setLineSpacing(5f, 1f)
        }

        root.addView(title)
        root.addView(subtitle)
        root.addView(output)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(root, ViewGroup.LayoutParams(-1, -2))
        }
        setContentView(scroll)

        output.text = runCatching { inspectMinecraft() }
            .getOrElse { error ->
                "Terjadi kesalahan saat memeriksa Minecraft:\n${error.javaClass.simpleName}: ${error.message}"
            }
    }

    private fun inspectMinecraft(): String {
        val pm = packageManager

        val appInfo = try {
            @Suppress("DEPRECATION")
            pm.getApplicationInfo(MINECRAFT_PACKAGE, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return """
                STATUS: MINECRAFT TIDAK DITEMUKAN

                Pastikan Minecraft Bedrock resmi sudah terpasang.
                """.trimIndent()
        }

        @Suppress("DEPRECATION")
        val packageInfo = pm.getPackageInfo(MINECRAFT_PACKAGE, 0)

        val apkPaths = buildList {
            add(appInfo.sourceDir)
            appInfo.splitSourceDirs?.forEach { add(it) }
        }.distinct()

        val report = StringBuilder()
        report.appendLine("STATUS: MINECRAFT TERDETEKSI")
        report.appendLine("Package: $MINECRAFT_PACKAGE")
        report.appendLine("Versi: ${packageInfo.versionName ?: "unknown"}")
        report.appendLine("Version code: ${packageInfo.longVersionCode}")
        report.appendLine("ABI perangkat: ${android.os.Build.SUPPORTED_ABIS.joinToString()}")
        report.appendLine()
        report.appendLine("APK INSTALLATION")
        report.appendLine("Jumlah APK: ${apkPaths.size}")
        report.appendLine("Native library dir:")
        report.appendLine(appInfo.nativeLibraryDir ?: "Tidak tersedia")
        report.appendLine()

        var totalArm64Libraries = 0
        var minecraftNativeFound = false

        apkPaths.forEachIndexed { index, path ->
            val apkFile = File(path)
            report.appendLine("[${index + 1}] ${apkFile.name}")
            report.appendLine("Path: $path")
            report.appendLine("Ukuran: ${formatBytes(apkFile.length())}")

            try {
                val arm64Libraries = ZipFile(apkFile).use { zip ->
                    val found = mutableListOf<String>()
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (!entry.isDirectory &&
                            entry.name.startsWith("lib/arm64-v8a/") &&
                            entry.name.endsWith(".so")
                        ) {
                            found.add(entry.name.removePrefix("lib/arm64-v8a/"))
                        }
                    }
                    found.sorted()
                }

                totalArm64Libraries += arm64Libraries.size
                val hasMinecraftPe = arm64Libraries.contains("libminecraftpe.so")
                if (hasMinecraftPe) minecraftNativeFound = true

                report.appendLine("ARM64 .so ditemukan: ${arm64Libraries.size}")
                report.appendLine(
                    "libminecraftpe.so: ${if (hasMinecraftPe) "DITEMUKAN" else "tidak ada di APK ini"}"
                )

                if (arm64Libraries.isNotEmpty()) {
                    report.appendLine("Daftar library:")
                    arm64Libraries.forEach { report.appendLine("  • $it") }
                }
            } catch (error: Exception) {
                report.appendLine("Gagal membaca APK: ${error.javaClass.simpleName}: ${error.message}")
            }
            report.appendLine()
        }

        report.appendLine("RINGKASAN DETEKSI")
        report.appendLine("Total library ARM64: $totalArm64Libraries")
        report.appendLine(
            "libminecraftpe.so: ${if (minecraftNativeFound) "DITEMUKAN" else "BELUM DITEMUKAN"}"
        )
        report.appendLine()
        report.appendLine("Native core: ${nativeCoreStatus()}")
        report.appendLine()
        report.appendLine("Catatan: Stage 2 hanya membaca metadata dan daftar isi APK.")
        report.appendLine("Belum ada file yang diekstrak atau library yang dijalankan.")

        return report.toString()
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "unknown"
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(java.util.Locale.US, "%.1f MB", mb)
    }

    private external fun nativeCoreStatus(): String
}
