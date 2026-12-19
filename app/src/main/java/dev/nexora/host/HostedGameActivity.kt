
package dev.nexora.host

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import android.widget.Toast
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

class HostedGameActivity : Activity() {

    companion object {
        private const val MC_PACKAGE = "com.mojang.minecraftpe"
        private const val HOST_ACTIVITY =
            "dev.nexora.host.HostedMinecraftActivity"
    }

    private val stagingDir: File
        get() = File(filesDir, "nexora/staging/arm64-v8a")

    private val crashFile: File
        get() = File(filesDir, "nexora/last_java_crash.txt")

    private val launchFile: File
        get() = File(filesDir, "nexora/last_launch.txt")

    private val traceFile: File
        get() = File(filesDir, "nexora/host_trace.txt")

    private lateinit var reportView: TextView
    private lateinit var subtitleView: TextView

    private var completeReport = ""
    private var launchedMinecraft = false

    private external fun nativeHostBootstrap(
        stagingPath: String,
        processName: String
    ): String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        installCrashLogger()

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
            text = "LAUNCH NEXORA GAME HOST"
            setOnClickListener {
                launchMinecraft()
            }
        }

        val copyButton = Button(this).apply {
            text = "COPY REPORT"
            setOnClickListener {
                refreshReport()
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

        completeReport = buildHostReport()
        reportView.text = completeReport
    }

    private fun installCrashLogger() {
        val previousHandler =
            Thread.getDefaultUncaughtExceptionHandler()

        Thread.setDefaultUncaughtExceptionHandler { thread, error ->

            try {
                crashFile.parentFile?.mkdirs()

                val stackTrace = StringWriter()
                error.printStackTrace(PrintWriter(stackTrace))

                crashFile.writeText(
                    buildString {
                        appendLine("NEXORA JAVA CRASH")
                        appendLine("==============================")
                        appendLine("TIME: ${System.currentTimeMillis()}")
                        appendLine("PROCESS: dev.nexora.host:game")
                        appendLine("THREAD: ${thread.name}")
                        appendLine()
                        appendLine(stackTrace.toString())
                    }
                )
            } catch (_: Throwable) {
                // Preserve the original crash handler.
            }

            previousHandler?.uncaughtException(thread, error)
        }
    }

    private fun launchMinecraft() {
        try {
            launchFile.parentFile?.mkdirs()

            // Start each attempt with a clean trace.
            traceFile.parentFile?.mkdirs()
            traceFile.writeText("")

            launchFile.writeText(
                buildString {
                    appendLine("NEXORA LAUNCH REQUEST")
                    appendLine("TIME: ${System.currentTimeMillis()}")
                    appendLine("TARGET: $HOST_ACTIVITY")
                    appendLine("PROCESS: dev.nexora.host:game")
                }
            )

            val intent = Intent().apply {
                setClassName(packageName, HOST_ACTIVITY)
            }

            launchedMinecraft = true

            appendReport(
                "\n\nNEXORA HOST LAUNCH\n" +
                "STATUS: ACTIVITY START REQUEST SENT\n" +
                "TARGET: $HOST_ACTIVITY\n" +
                "PROCESS: dev.nexora.host:game\n" +
                "TRACE: CLEARED FOR THIS ATTEMPT"
            )

            subtitleView.text = "STARTING IN-PROCESS HOST"

            startActivity(intent)

        } catch (e: Exception) {
            launchedMinecraft = false

            appendReport(
                "\n\nNEXORA HOST START FAILED\n" +
                "${e.javaClass.simpleName}: ${e.message}"
            )

            refreshReport()

            Toast.makeText(
                this,
                "NEXORA host gagal: ${e.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onResume() {
        super.onResume()

        if (launchedMinecraft) {
            launchedMinecraft = false

            subtitleView.text = "NEXORA RUNTIME RESUMED"

            appendReport(
                "\n\nNEXORA ACTIVITY RESUMED\n" +
                "Host launch returned control to NEXORA."
            )

            refreshReport()
        }
    }

    private fun refreshReport() {
        val trace = readFile(traceFile)
        val crash = readFile(crashFile)

        completeReport = buildString {
            append(buildHostReport())

            appendLine()
            appendLine()
            appendLine("HOST ACTIVITY TRACE")
            appendLine("==============================")

            if (trace.isBlank()) {
                appendLine("NO TRACE RECORDED")
            } else {
                appendLine(trace)
            }

            appendLine()
            appendLine("LAST JAVA CRASH")
            appendLine("==============================")

            if (crash.isBlank()) {
                appendLine("NONE RECORDED")
            } else {
                appendLine(crash)
            }
        }

        reportView.text = completeReport
    }

    private fun readFile(file: File): String {
        return try {
            if (file.isFile) file.readText() else ""
        } catch (e: Exception) {
            "READ ERROR: ${e.message}"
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
            appendLine("Target: $HOST_ACTIVITY")
            appendLine("In-process Activity launch: REQUESTED")
            appendLine("Game initialization: NOT VERIFIED")
            appendLine("External Android launch: DISABLED")

            if (launchFile.isFile) {
                appendLine()
                appendLine("LAST LAUNCH RECORD")
                appendLine(readFile(launchFile))
            }
        }
    }
}
