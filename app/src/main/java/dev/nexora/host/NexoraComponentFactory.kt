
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
                    NexoraApplication.classLoaderError
                        ?: "Unknown Minecraft classloader error"
                )

            Log.i(TAG, "Loading HostedMinecraftActivity")

            return gameLoader
                .loadClass(className)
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
                ?: throw IllegalStateException(
                    NexoraApplication.classLoaderError
                        ?: "Unknown Minecraft classloader error"
                )

            Log.i(TAG, "Loading Minecraft ImportService")

            return gameLoader
                .loadClass(className)
                .getDeclaredConstructor()
                .newInstance() as Service
        }

        return super.instantiateService(cl, className, intent)
    }

    companion object {
        private const val TAG = "NEXORA-FACTORY"

        private const val HOST_ACTIVITY =
            "dev.nexora.host.HostedMinecraftActivity"

        private const val IMPORT_SERVICE =
            "com.mojang.minecraftpe.ImportService"
    }
}
