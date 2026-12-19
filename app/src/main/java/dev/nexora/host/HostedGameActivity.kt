
package dev.nexora.host

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Display
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

class HostedGameActivity : Activity() {

    companion object {
        private const val MC_PACKAGE = "com.mojang.minecraftpe"
        private const val PREFS_NAME = "nexora_frame_pacing"
        private const val PREF_MODE = "display_mode"
        private const val MODE_SYSTEM = "SYSTEM"
        private const val MODE_HIGHEST = "HIGHEST"
    }

    private val stagingDir: File
        get() = File(filesDir, "nexora/staging/arm64-v8a")

    private lateinit var reportView: TextView
    private lateinit var subtitleView: TextView
    private lateinit var frameButton: Button

    private var completeReport = ""
    private var launchedMinecraft = false
    private var frameMode = MODE_HIGHEST

    private external fun nativeHostBootstrap(
        stagingPath: String,
        processName: String
    ): String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        frameMode = getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        ).getString(PREF_MODE, MODE_HIGHEST) ?: MODE_HIGHEST

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 20, 24, 20)
            setBackgroundColor(Color.rgb(12, 14, 22))
        }

        val title = TextView(this).apply {
            text = "NEXORA GAME HOST"
            textSize = 25f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }

        subtitleView = TextView(this).apply {
            text = "NATIVE RUNTIME ENVIRONMENT"
            textSize = 12f
            setTextColor(Color.rgb(130, 160, 210))
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 18)
        }

        reportView = TextView(this).apply {
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.rgb(220, 225, 235))
            gravity = Gravity.TOP or Gravity.START
            setLineSpacing(5f, 1f)
            setTextIsSelectable(true)
            setPadding(14, 14, 14, 14)
            setBackgroundColor(Color.rgb(20, 24, 36))
        }

        val scrollView = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = true
            addView(
                reportView,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

        val launchButton = Button(this).apply {
            text = "LAUNCH INSTALLED MINECRAFT"
            setOnClickListener {
                launchMinecraft()
            }
        }

        frameButton = Button(this).apply {
            setOnClickListener {
                toggleFrameMode()
            }
        }

        val copyButton = Button(this).apply {
            text = "COPY REPORT"
            setOnClickListener {
                copyReport()
            }
        }

        val backButton = Button(this).apply {
            text = "BACK TO NEXORA"
            setOnClickListener {
                finish()
            }
        }

        root.addView(title)

        root.addView(
            subtitleView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        root.addView(
            scrollView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        root.addView(
            frameButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        root.addView(
            launchButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        root.addView(
            copyButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        root.addView(
            backButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        setContentView(root)

        applyFrameMode()
        updateFrameButton()

        completeReport = buildHostReport()
        reportView.text = completeReport

        appendReport("\n\n${buildFrameReport()}")
    }

    private fun toggleFrameMode() {
        frameMode = if (frameMode == MODE_HIGHEST) {
            MODE_SYSTEM
        } else {
            MODE_HIGHEST
        }

        getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        ).edit()
            .putString(PREF_MODE, frameMode)
            .apply()

        val result = applyFrameMode()
        updateFrameButton()

        appendReport("\n\nFRAME PACING SETTING\n$result")

        Toast.makeText(
            this,
            "Display mode: $frameMode",
            Toast.LENGTH_SHORT
        ).show()
    }

    @Suppress("DEPRECATION")
    private fun applyFrameMode(): String {
        return try {
            val attributes = window.attributes

            if (frameMode == MODE_SYSTEM) {
                attributes.preferredDisplayModeId = 0
                window.attributes = attributes

                "MODE: SYSTEM DEFAULT\n" +
                "Preferred display mode cleared."
            } else {
                val display: Display =
                    if (android.os.Build.VERSION.SDK_INT >= 30) {
                        display ?: windowManager.defaultDisplay
                    } else {
                        windowManager.defaultDisplay
                    }

                val current = display.mode
                var best = current

                for (candidate in display.supportedModes) {
                    val sameResolution =
                        candidate.physicalWidth == current.physicalWidth &&
                        candidate.physicalHeight == current.physicalHeight

                    if (
                        sameResolution &&
                        candidate.refreshRate > best.refreshRate
                    ) {
                        best = candidate
                    }
                }

                attributes.preferredDisplayModeId = best.modeId
                window.attributes = attributes

                "MODE: HIGHEST REFRESH RATE\n" +
                "SELECTED: ${best.refreshRate} Hz\n" +
                "RESOLUTION: ${best.physicalWidth}x${best.physicalHeight}\n" +
                "DISPLAY MODE ID: ${best.modeId}"
            }
        } catch (e: Exception) {
            "FRAME MODE ERROR\n${e.javaClass.simpleName}: ${e.message}"
        }
    }

    private fun updateFrameButton() {
        frameButton.text = if (frameMode == MODE_HIGHEST) {
            "FRAME PACING: HIGHEST REFRESH RATE"
        } else {
            "FRAME PACING: SYSTEM DEFAULT"
        }
    }

    private fun buildFrameReport(): String {
        return "NEXORA FRAME PACING\n" +
            "==============================\n" +
            "SETTING: $frameMode\n" +
            applyFrameMode() +
            "\n\nSCOPE: NEXORA ACTIVITY DISPLAY\n" +
            "GAME FPS CONTROL: NOT IMPLEMENTED"
    }

    private fun launchMinecraft() {
        val launchIntent = packageManager
            .getLaunchIntentForPackage(MC_PACKAGE)

        if (launchIntent == null) {
            Toast.makeText(
                this,
                "Minecraft launcher activity tidak ditemukan.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        try {
            launchedMinecraft = true

            launchIntent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
            )

            startActivity(launchIntent)

            subtitleView.text = "MINECRAFT LAUNCH REQUEST SENT"

            appendReport(
                "\n\nEXTERNAL GAME LAUNCH\n" +
                "STATUS: LAUNCH REQUEST SENT\n" +
                "PACKAGE: $MC_PACKAGE\n" +
                "MODE: ANDROID APP LAUNCH\n" +
                "PROCESS: SEPARATE FROM NEXORA"
            )
        } catch (e: Exception) {
            launchedMinecraft = false

            appendReport(
                "\n\nMINECRAFT LAUNCH FAILED\n" +
                "${e.javaClass.simpleName}: ${e.message}"
            )

            Toast.makeText(
                this,
                "Gagal membuka Minecraft: ${e.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onResume() {
        super.onResume()

        val result = applyFrameMode()

        if (::frameButton.isInitialized) {
            updateFrameButton()
        }

        if (launchedMinecraft) {
            launchedMinecraft = false

            subtitleView.text = "NEXORA RUNTIME RESUMED"

            appendReport(
                "\n\nNEXORA ACTIVITY RESUMED\n" +
                "Minecraft was launched through Android.\n" +
                "Minecraft remains a separate application process.\n\n" +
                "DISPLAY MODE REAPPLIED:\n$result"
            )
        }
    }

    private fun appendReport(message: String) {
        completeReport += message
        reportView.text = completeReport
    }

    private fun copyReport() {
        val clipboard = getSystemService(
            Context.CLIPBOARD_SERVICE
        ) as ClipboardManager

        val clip = ClipData.newPlainText(
            "NEXORA Report",
            completeReport
        )

        clipboard.setPrimaryClip(clip)

        Toast.makeText(
            this,
            "Report copied successfully",
            Toast.LENGTH_SHORT
        ).show()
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
            packageManager.getApplicationInfo(
                MC_PACKAGE,
                0
            )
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
            appendLine("NEXORA GAME HOST")
            appendLine("==============================")
            appendLine()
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
            appendLine()
            appendLine(nativeReport)

            appendLine()
            appendLine("GAME LAUNCH")
            appendLine("Ready to launch installed Minecraft.")

            appendLine()
            appendLine("MINECRAFT RUNTIME")
            appendLine("Native in-process hosting: NOT IMPLEMENTED")
            appendLine("External Android launch: AVAILABLE")
        }
    }
}
