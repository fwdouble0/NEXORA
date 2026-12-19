
package dev.nexora.host

import android.app.Activity
import android.os.Build
import android.util.Log
import android.view.Display
import android.view.WindowManager

class FramePacingController(
    private val activity: Activity
) {
    companion object {
        private const val TAG = "NEXORA_FRAME_PACING"
        private const val PREFS = "nexora_frame_pacing"
        private const val KEY_MODE = "refresh_mode"

        const val MODE_SYSTEM = "system"
        const val MODE_HIGHEST = "highest"
    }

    data class Result(
        val success: Boolean,
        val requestedHz: Float,
        val currentHz: Float,
        val modeId: Int,
        val message: String
    )

    fun currentMode(): String {
        return activity.getSharedPreferences(
            PREFS,
            0
        ).getString(KEY_MODE, MODE_HIGHEST)
            ?: MODE_HIGHEST
    }

    fun setMode(mode: String): Result {
        require(
            mode == MODE_SYSTEM || mode == MODE_HIGHEST
        ) {
            "Unsupported refresh mode"
        }

        activity.getSharedPreferences(PREFS, 0)
            .edit()
            .putString(KEY_MODE, mode)
            .apply()

        return apply()
    }

    fun apply(): Result {
        if (Build.VERSION.SDK_INT < 23) {
            return Result(
                false, 0f, 0f, -1,
                "Display mode selection requires Android 6.0+"
            )
        }

        val display = if (Build.VERSION.SDK_INT >= 30) {
            activity.display
        } else {
            @Suppress("DEPRECATION")
            activity.windowManager.defaultDisplay
        } ?: return Result(
            false, 0f, 0f, -1,
            "Display unavailable"
        )

        val current = display.mode
        val mode = currentMode()

        if (mode == MODE_SYSTEM) {
            val params = activity.window.attributes
            params.preferredDisplayModeId = 0
            activity.window.attributes = params

            return Result(
                true,
                0f,
                display.refreshRate,
                current.modeId,
                "System default requested"
            )
        }

        val bestMode = display.supportedModes
            .filter {
                it.physicalWidth == current.physicalWidth &&
                it.physicalHeight == current.physicalHeight
            }
            .maxByOrNull {
                it.refreshRate
            } ?: current

        val params = activity.window.attributes
        params.preferredDisplayModeId = bestMode.modeId
        activity.window.attributes = params

        Log.i(
            TAG,
            "Requested ${bestMode.refreshRate} Hz, " +
                "mode=${bestMode.modeId}"
        )

        return Result(
            true,
            bestMode.refreshRate,
            display.refreshRate,
            bestMode.modeId,
            "Highest refresh rate requested"
        )
    }
}
