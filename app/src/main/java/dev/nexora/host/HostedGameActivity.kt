
package dev.nexora.host

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File

class HostedGameActivity : Activity() {

    companion object {
        private const val MC_PACKAGE = "com.mojang.minecraftpe"
    }

    private val stagingDir: File
        get() = File(filesDir, "nexora/staging/arm64-v8a")

    private external fun nativeHostBootstrap(
        stagingPath: String,
        processName: String
    ): String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 28, 28, 28)
            setBackgroundColor(Color.rgb(12, 14, 22))
        }

        val title = TextView(this).apply {
            text = "NEXORA GAME HOST"
            textSize = 25f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }

        val subtitle = TextView(this).apply {
            text = "NATIVE BOOTSTRAP V1"
            textSize = 12f
            setTextColor(Color.rgb(130, 160, 210))
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 24)
        }

        val report = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.rgb(220, 225, 235))
            gravity = Gravity.CENTER
            setLineSpacing(6f, 1f)
        }

        val backButton = Button(this).apply {
            text = "BACK TO NEXORA"
            setOnClickListener { finish() }
        }

        root.addView(title)
        root.addView(subtitle)
        root.addView(report)
        root.addView(backButton)

        setContentView(root)

        report.text = buildHostReport()
    }

    private fun buildHostReport(): String {
        val processName = try {
            File("/proc/self/cmdline")
                .readText()
                .substringBefore('\u0000')
        } catch (_: Exception) {
            "Unavailable"
        }

        val minecraftInstalled = try {
            @Suppress("DEPRECATION")
            packageManager.getApplicationInfo(MC_PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }

        val libraries = stagingDir.listFiles()
            ?.filter {
                it.isFile &&
                it.extension == "so" &&
                it.length() > 0
            }
            ?: emptyList()

        val minecraftLibrary = File(
            stagingDir,
            "libminecraftpe.so"
        )

        val nativeReport = try {
            System.loadLibrary("nexora_core")

            nativeHostBootstrap(
                stagingDir.absolutePath,
                processName
            )
        } catch (e: UnsatisfiedLinkError) {
            "NATIVE BOOTSTRAP FAILED\n${e.message}"
        } catch (e: Exception) {
            "NATIVE BOOTSTRAP ERROR\n${e.message}"
        }

        return buildString {
            appendLine("PROCESS")
            appendLine(processName)
            appendLine()

            appendLine(
                "GAME INSTALLED: " +
                    if (minecraftInstalled) "YES" else "NO"
            )

            appendLine("STAGED LIBRARIES: ${libraries.size}")

            appendLine(
                "MINECRAFT LIBRARY: " +
                    if (minecraftLibrary.isFile) "FOUND" else "MISSING"
            )

            appendLine()
            appendLine("NATIVE BOOTSTRAP")
            appendLine(nativeReport)

            appendLine()
            appendLine("MINECRAFT STATUS")
            appendLine("Minecraft library has NOT been loaded.")
        }
    }
}
