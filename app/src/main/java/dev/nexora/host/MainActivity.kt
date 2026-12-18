package dev.nexora.host

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup
import android.graphics.Color

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 48, 28, 28)
            setBackgroundColor(Color.rgb(12, 14, 22))
        }
        val title = TextView(this).apply {
            text = "NEXORA"
            textSize = 30f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }
        val subtitle = TextView(this).apply {
            text = "BEDROCK HOST RUNTIME"
            textSize = 12f
            setTextColor(Color.rgb(130, 160, 210))
            setPadding(0, 4, 0, 28)
        }
        val status = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.WHITE)
        }
        val details = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.LTGRAY)
            setPadding(0, 14, 0, 0)
        }

        val pm = packageManager
        val installed = try {
            @Suppress("DEPRECATION")
            pm.getApplicationInfo("com.mojang.minecraftpe", 0)
        } catch (_: PackageManager.NameNotFoundException) { null }

        if (installed == null) {
            status.text = "Minecraft Bedrock tidak terdeteksi."
            details.text = "Pastikan Minecraft resmi dari Play Store sudah terpasang."
        } else {
            val pkg = pm.getPackageInfo("com.mojang.minecraftpe", 0)
            val version = pkg.versionName ?: "Tidak diketahui"
            status.text = "Minecraft Bedrock terdeteksi."
            details.text = "Package: com.mojang.minecraftpe\nVersi: $version\nABI perangkat: ${android.os.Build.SUPPORTED_ABIS.joinToString()}"
        }

        val nativeInfo = TextView(this).apply {
            text = "Native core: ${nativeCoreStatus()}"
            textSize = 12f
            setTextColor(Color.rgb(150, 170, 190))
            setPadding(0, 32, 0, 0)
        }

        root.addView(title)
        root.addView(subtitle)
        root.addView(status)
        root.addView(details)
        root.addView(nativeInfo)
        setContentView(root, ViewGroup.LayoutParams(-1, -1))
    }

    private external fun nativeCoreStatus(): String

    companion object {
        init { System.loadLibrary("nexora_core") }
    }
}
