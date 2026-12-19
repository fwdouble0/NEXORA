
package dev.nexora.host

import android.app.Activity
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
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

        private const val GAME_PROCESS_SUFFIX = ":game"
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
                        appendLine(
                            "PROCESS: ${android.app.Application.getProcessName()}"
                        )
                        appendLine("PID: ${android.os.Process.myPid()}")
                        appendLine("THREAD: ${thread.name}")
                        appendLine()
                        appendLine(stackTrace.toString())
                    }
                )
            } catch (_: Throwable) {
                // Preserve original crash handler.
            }

            previousHandler?.uncaughtException(thread, error)
        }
    }

    /**
     * MagicLoader-style pre-boot:
     * load the staged dependency graph before Android
     * instantiates HostedMinecraftActivity.
     */
    private fun launchMinecraft() {
        try {
            launchFile.parentFile?.mkdirs()
            traceFile.parentFile?.mkdirs()

            // Clear trace for this launch attempt.
            traceFile.writeText("")

            appendReport(
                "\n\nNEXORA MAGICLOADER-STYLE PRE-BOOT\n" +
                "Preparing Minecraft native dependencies..."
            )

            subtitleView.text = "LOADING MINECRAFT RUNTIME"

            // This must happen BEFORE startActivity().
            val loadReport = MinecraftLibraryLoader.load(this)

            appendReport("\n\n$loadReport")

            launchFile.writeText(
                buildString {
                    appendLine("NEXORA LAUNCH REQUEST")
                    appendLine("TIME: ${System.currentTimeMillis()}")
                    appendLine("TARGET: $HOST_ACTIVITY")
                    appendLine("PROCESS: $packageName$GAME_PROCESS_SUFFIX")
                    appendLine("PRE-BOOT LIBRARIES: LOADED")
                    appendLine("MINECRAFT CORE: LOADED")
                }
            )

            appendReport(
                "\n\nSTARTING HOSTED MINECRAFT ACTIVITY\n" +
                "Native dependencies loaded before Activity creation."
            )

            subtitleView.text = "STARTING MINECRAFT"

            launchedMinecraft = true

            val intent = Intent().apply {
                setClassName(packageName, HOST_ACTIVITY)
            }

            startActivity(intent)

        } catch (t: Throwable) {
            launchedMinecraft = false

            appendReport(
                "\n\nNEXORA PRE-BOOT / HOST FAILED\n" +
                "${t.javaClass.name}: ${t.message}\n\n" +
                t.stackTraceToString()
            )

            refreshReport()

            Toast.makeText(
                this,
                "NEXORA host failed: ${t.message}",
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
        val exitReport = getPreviousGameExitReport()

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

            appendLine()
            appendLine(exitReport)
        }

        reportView.text = completeReport
    }

    private fun getPreviousGameExitReport(): String {
        if (Build.VERSION.SDK_INT < 30) {
            return buildString {
                appendLine("PREVIOUS GAME PROCESS EXIT")
                appendLine("==============================")
                appendLine("NOT AVAILABLE")
                appendLine("Requires Android API 30 or newer.")
            }
        }

        return try {
            val manager = getSystemService(
                Context.ACTIVITY_SERVICE
            ) as ActivityManager

            val exits = manager.getHistoricalProcessExitReasons(
                packageName,
                0,
                20
            )

            val gameProcess = "$packageName$GAME_PROCESS_SUFFIX"

            val gameExits = exits.filter {
                it.processName == gameProcess
            }

            buildString {
                appendLine("PREVIOUS GAME PROCESS EXIT")
                appendLine("==============================")
                appendLine("TARGET PROCESS: $gameProcess")
                appendLine()

                if (gameExits.isEmpty()) {
                    appendLine("NO PREVIOUS GAME PROCESS EXIT RECORD")
                    return@buildString
                }

                for ((index, exit) in gameExits.withIndex()) {
                    appendLine("EXIT RECORD ${index + 1}")
                    appendLine("------------------------------")
                    appendLine("PID: ${exit.pid}")
                    appendLine("PROCESS: ${exit.processName}")
                    appendLine("REASON: ${reasonName(exit.reason)}")
                    appendLine("REASON CODE: ${exit.reason}")
                    appendLine("DESCRIPTION: ${exit.description ?: "None"}")
                    appendLine("STATUS: ${exit.status}")
                    appendLine("TIMESTAMP: ${exit.timestamp}")
                    appendLine("IMPORTANCE: ${exit.importance}")
                    appendLine("PSS: ${exit.pss} KB")
                    appendLine("RSS: ${exit.rss} KB")
                    appendLine()
                }
            }
        } catch (t: Throwable) {
            buildString {
                appendLine("PREVIOUS GAME PROCESS EXIT")
                appendLine("==============================")
                appendLine("EXIT INFO ERROR")
                appendLine(t.stackTraceToString())
            }
        }
    }

    private fun reasonName(reason: Int): String {
        return when (reason) {
            ApplicationExitInfo.REASON_UNKNOWN ->
                "UNKNOWN"

            ApplicationExitInfo.REASON_EXIT_SELF ->
                "EXIT SELF"

            ApplicationExitInfo.REASON_SIGNALED ->
                "SIGNALED"

            ApplicationExitInfo.REASON_LOW_MEMORY ->
                "LOW MEMORY"

            ApplicationExitInfo.REASON_CRASH ->
                "JAVA CRASH"

            ApplicationExitInfo.REASON_CRASH_NATIVE ->
                "NATIVE CRASH"

            ApplicationExitInfo.REASON_ANR ->
                "ANR"

            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE ->
                "INITIALIZATION FAILURE"

            ApplicationExitInfo.REASON_PERMISSION_CHANGE ->
                "PERMISSION CHANGE"

            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE ->
                "EXCESSIVE RESOURCE USAGE"

            ApplicationExitInfo.REASON_USER_REQUESTED ->
                "USER REQUESTED"

            ApplicationExitInfo.REASON_USER_STOPPED ->
                "USER STOPPED"

            ApplicationExitInfo.REASON_DEPENDENCY_DIED ->
                "DEPENDENCY DIED"

            ApplicationExitInfo.REASON_OTHER ->
                "OTHER"

            else ->
                "UNRECOGNIZED ($reason)"
        }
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

        // IMPORTANT:
        // Do not load native libraries from report generation.
        // The actual dependency load belongs to launchMinecraft().
        val nativeReport =
            "STAGE 6B PRELOAD: DISABLED\n" +
            "Dependency loading is handled by MinecraftLibraryLoader " +
            "during the launch pre-boot sequence.\n" +
            "No native game libraries are loaded while building this report."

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
