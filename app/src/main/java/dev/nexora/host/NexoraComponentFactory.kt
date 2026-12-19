
package dev.nexora.host

import android.app.Activity
import android.app.AppComponentFactory
import android.app.Service
import android.content.Intent
import android.util.Log
import java.io.File

class NexoraComponentFactory : AppComponentFactory() {

    private fun trace(message: String) {
        Log.i(TAG, message)

        try {
            val app = NexoraApplication.instance ?: return
            val directory = File(app.filesDir, "nexora")
            directory.mkdirs()

            File(directory, "host_trace.txt").appendText(
                "${System.currentTimeMillis()} | FACTORY | $message\n"
            )
        } catch (t: Throwable) {
            Log.e(TAG, "Cannot write factory trace", t)
        }
    }

    override fun instantiateActivity(
        cl: ClassLoader,
        className: String,
        intent: Intent?
    ): Activity {
        trace("INSTANTIATE REQUEST: $className")
        trace("FRAMEWORK CLASSLOADER: $cl")

        if (className == HOST_ACTIVITY) {
            try {
                val gameLoader =
                    NexoraApplication.gameClassLoader
                        ?: throw IllegalStateException(
                            NexoraApplication.classLoaderError
                                ?: "Game classloader unavailable"
                        )

                trace("GAME CLASSLOADER: $gameLoader")

                val activityClass =
                    gameLoader.loadClass(className)

                trace("CLASS LOADED: ${activityClass.name}")
                trace("CLASS ORIGIN: ${activityClass.classLoader}")
                trace("SUPERCLASS: ${activityClass.superclass?.name}")

                val instance = activityClass
                    .getDeclaredConstructor()
                    .newInstance() as Activity

                trace("ACTIVITY INSTANCE CREATED: ${instance.javaClass.name}")

                return instance
            } catch (t: Throwable) {
                trace("ACTIVITY INSTANTIATION FAILED: $t")
                Log.e(TAG, "Activity instantiation failed", t)
                throw t
            }
        }

        return super.instantiateActivity(cl, className, intent)
    }

    override fun instantiateService(
        cl: ClassLoader,
        className: String,
        intent: Intent?
    ): Service {
        trace("SERVICE REQUEST: $className")

        if (className == IMPORT_SERVICE) {
            val gameLoader =
                NexoraApplication.gameClassLoader
                    ?: throw IllegalStateException(
                        NexoraApplication.classLoaderError
                            ?: "Game classloader unavailable"
                    )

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
