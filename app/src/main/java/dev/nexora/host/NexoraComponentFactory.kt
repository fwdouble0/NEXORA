
package dev.nexora.host

import android.app.Activity
import android.app.AppComponentFactory
import android.app.Application
import android.app.Service
import android.content.Intent
import android.os.Process
import android.util.Log
import java.io.File
import java.io.FileOutputStream

class NexoraComponentFactory : AppComponentFactory() {

    private fun trace(message: String) {
        val pid = Process.myPid()
        val process = Application.getProcessName()

        val line =
            "${System.currentTimeMillis()} | PID=$pid | PROCESS=$process | FACTORY | $message\n"

        Log.i(TAG, line.trim())

        try {
            val app = NexoraApplication.instance ?: return
            val directory = File(app.filesDir, "nexora")
            directory.mkdirs()

            val file = File(directory, "host_trace.txt")

            FileOutputStream(file, true).use {
                it.write(line.toByteArray(Charsets.UTF_8))
                it.fd.sync()
            }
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

        if (className == HOST_ACTIVITY) {
            try {
                trace("BEFORE GET GAME CLASSLOADER")

                val gameLoader =
                    NexoraApplication.gameClassLoader
                        ?: throw IllegalStateException(
                            NexoraApplication.classLoaderError
                                ?: "Game classloader unavailable"
                        )

                trace("GAME CLASSLOADER READY: $gameLoader")
                trace("BEFORE LOAD ACTIVITY CLASS")

                val activityClass = gameLoader.loadClass(className)

                trace("CLASS LOADED: ${activityClass.name}")
                trace("CLASS ORIGIN: ${activityClass.classLoader}")
                trace("SUPERCLASS: ${activityClass.superclass?.name}")

                trace("BEFORE GET DECLARED CONSTRUCTOR")

                val constructor = activityClass.getDeclaredConstructor()

                trace("CONSTRUCTOR LOOKUP SUCCESS")
                trace("BEFORE CONSTRUCTOR INVOCATION")

                val rawInstance = constructor.newInstance()

                trace("AFTER CONSTRUCTOR INVOCATION")
                trace("INSTANCE TYPE: ${rawInstance.javaClass.name}")

                trace("BEFORE ACTIVITY CAST")

                val instance = rawInstance as Activity

                trace("ACTIVITY INSTANCE CREATED: ${instance.javaClass.name}")

                return instance

            } catch (t: Throwable) {
                trace("ACTIVITY INSTANTIATION FAILED: ${Log.getStackTraceString(t)}")
                Log.e(TAG, "Activity instantiation failed", t)
                throw t
            }
        }

        trace("DEFAULT ACTIVITY INSTANTIATION: $className")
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

            trace("BEFORE IMPORT SERVICE LOAD")

            val service = gameLoader
                .loadClass(className)
                .getDeclaredConstructor()
                .newInstance() as Service

            trace("IMPORT SERVICE CREATED")
            return service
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
