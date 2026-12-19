
package dev.nexora.host

import android.content.Context
import android.content.res.AssetManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import com.mojang.minecraftpe.MainActivity

/**
 * Minecraft Activity hosted inside the NEXORA game process.
 *
 * Native libraries are loaded by MinecraftLibraryLoader
 * before this Activity is instantiated.
 */
class HostedMinecraftActivity : MainActivity() {

    private var mergedAssets: AssetManager? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        Log.i(TAG, "Minecraft Activity onCreate entered")

        try {
            forceWebview = true

            Log.i(TAG, "Calling Minecraft MainActivity.onCreate")
            super.onCreate(savedInstanceState)

            Log.i(TAG, "Minecraft MainActivity.onCreate returned")

            applySavedDisplayMode()

            Log.i(TAG, "NEXORA hosted Activity initialization completed")

        } catch (t: Throwable) {
            Log.e(TAG, "Minecraft Activity initialization failed", t)
            throw RuntimeException(
                "NEXORA Minecraft Activity initialization failed: ${t.message}",
                t
            )
        }
    }

    override fun getAssets(): AssetManager {
        mergedAssets?.let { return it }

        try {
            val manager = AssetManager::class.java
                .getDeclaredConstructor()
                .newInstance()

            val addAssetPath = AssetManager::class.java
                .getMethod("addAssetPath", String::class.java)

            // Installed Minecraft package assets.
            val gameContext = createPackageContext(
                NexoraApplication.MC_PACKAGE,
                Context.CONTEXT_INCLUDE_CODE
            )

            val gameInfo = gameContext.applicationInfo

            addAssetPath.invoke(manager, gameInfo.sourceDir)

            gameInfo.splitSourceDirs?.forEach { split ->
                addAssetPath.invoke(manager, split)
            }

            // NEXORA package assets.
            addAssetPath.invoke(manager, applicationInfo.sourceDir)

            applicationInfo.splitSourceDirs?.forEach { split ->
                addAssetPath.invoke(manager, split)
            }

            mergedAssets = manager

            Log.i(TAG, "Merged Minecraft AssetManager created")

            return manager

        } catch (t: Throwable) {
            Log.e(TAG, "Merged Minecraft AssetManager creation failed", t)

            throw IllegalStateException(
                "Cannot create Minecraft AssetManager",
                t
            )
        }
    }

    private fun applySavedDisplayMode() {
        try {
            val mode = getSharedPreferences(
                "nexora_frame_pacing",
                MODE_PRIVATE
            ).getString("display_mode", "SYSTEM") ?: "SYSTEM"

            if (mode != "HIGHEST") {
                Log.i(TAG, "Display mode: SYSTEM")
                return
            }

            val targetDisplay = if (Build.VERSION.SDK_INT >= 30) {
                display
            } else {
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay
            }

            if (targetDisplay == null) {
                Log.w(TAG, "Display unavailable")
                return
            }

            val currentMode = targetDisplay.mode

            val fastestMode = targetDisplay.supportedModes
                .filter {
                    it.physicalWidth == currentMode.physicalWidth &&
                    it.physicalHeight == currentMode.physicalHeight
                }
                .maxByOrNull { it.refreshRate }
                ?: currentMode

            val attributes = window.attributes
            attributes.preferredDisplayModeId = fastestMode.modeId
            window.attributes = attributes

            Log.i(
                TAG,
                "Display mode HIGHEST: ${fastestMode.refreshRate} Hz, " +
                    "mode ID ${fastestMode.modeId}"
            )

        } catch (t: Throwable) {
            Log.e(TAG, "Could not apply saved display mode", t)
        }
    }

    companion object {
        private const val TAG = "NEXORA-HOST"
    }
}
