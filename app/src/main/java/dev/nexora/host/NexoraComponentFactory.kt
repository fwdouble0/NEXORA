package dev.nexora.host

import android.app.Activity
import android.app.AppComponentFactory
import android.app.Service
import android.content.Intent
import android.util.Log

class NexoraComponentFactory : AppComponentFactory() {
    override fun instantiateActivity(
        cl: ClassLoader,
        className: String,
        intent: Intent?
    ): Activity {
        if (className == HOST_ACTIVITY) {
            val gameLoader = NexoraApplication.gameClassLoader
                ?: throw IllegalStateException(
                    "Minecraft classloader unavailable. Check package code access and APK splits."
                )
            Log.i(TAG, "Instantiating hosted Activity through Minecraft classloader")
            return gameLoader.loadClass(className)
                .getDeclaredConstructor()
                .newInstance() as Activity
        }
        return super.instantiateActivity(cl, className, intent)
    }

    override fun instantiateService(
        cl: ClassLoader,
        className: String,
        intent: Intent?
    ): Service {
        if (className == IMPORT_SERVICE) {
            val gameLoader = NexoraApplication.gameClassLoader
                ?: throw IllegalStateException("Minecraft classloader unavailable for ImportService")
            return gameLoader.loadClass(className)
                .getDeclaredConstructor()
                .newInstance() as Service
        }
        return super.instantiateService(cl, className, intent)
    }

    companion object {
        private const val TAG = "NEXORA-HOST"
        private const val HOST_ACTIVITY = "dev.nexora.host.HostedMinecraftActivity"
        private const val IMPORT_SERVICE = "com.mojang.minecraftpe.ImportService"
    }
}
