
package dev.nexora.host

import android.app.Application
import android.content.Context
import android.util.Log
import dalvik.system.DexClassLoader
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

class NexoraApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        instance = this

        try {
            val gameContext = createPackageContext(
                MC_PACKAGE,
                Context.CONTEXT_INCLUDE_CODE
            )

            val gameInfo = gameContext.applicationInfo
            val ownInfo = applicationInfo

            val dexPaths = ArrayList<String>()
            dexPaths += ownInfo.sourceDir
            ownInfo.splitSourceDirs?.let { dexPaths.addAll(it) }
            dexPaths += gameInfo.sourceDir
            gameInfo.splitSourceDirs?.let { dexPaths.addAll(it) }

            val nativePaths = listOfNotNull(
                File(filesDir, "nexora/staging/arm64-v8a").absolutePath,
                ownInfo.nativeLibraryDir,
                gameInfo.nativeLibraryDir
            ).distinct().joinToString(File.pathSeparator)

            val optimized = File(
                codeCacheDir,
                "nexora-game-dex"
            ).apply { mkdirs() }

            require(dexPaths.isNotEmpty()) {
                "No APK dex paths found"
            }

            dexPaths.forEach {
                require(File(it).exists()) {
                    "APK path does not exist: $it"
                }
            }

            gameClassLoader = NexoraGameClassLoader(
                dexPaths.distinct().joinToString(File.pathSeparator),
                optimized.absolutePath,
                nativePaths,
                classLoader!!
            )

            classLoaderError = null

            Log.i(TAG, "NEXORA classloader created")
            Log.i(TAG, "DEX paths: ${dexPaths.size}")
            Log.i(TAG, "Native paths: $nativePaths")

            // Verify the installed Minecraft Activity can be resolved.
            val gameActivity = gameClassLoader!!.loadClass(
                "com.mojang.minecraftpe.MainActivity"
            )

            Log.i(TAG, "Minecraft MainActivity found: ${gameActivity.name}")

        } catch (t: Throwable) {
            gameClassLoader = null

            val writer = StringWriter()
            t.printStackTrace(PrintWriter(writer))

            classLoaderError = writer.toString()

            Log.e(TAG, "Minecraft classloader initialization failed", t)
        }
    }

    companion object {
        private const val TAG = "NEXORA-CLASSLOADER"

        const val MC_PACKAGE = "com.mojang.minecraftpe"

        @Volatile
        var instance: NexoraApplication? = null
            private set

        @Volatile
        var gameClassLoader: ClassLoader? = null
            private set

        @Volatile
        var classLoaderError: String? = null
            private set
    }
}

class NexoraGameClassLoader(
    dexPath: String,
    optimizedDirectory: String,
    librarySearchPath: String,
    parent: ClassLoader
) : DexClassLoader(
    dexPath,
    optimizedDirectory,
    librarySearchPath,
    parent
) {

    override fun loadClass(
        name: String,
        resolve: Boolean
    ): Class<*> {
        synchronized(this) {
            var loaded = findLoadedClass(name)

            if (loaded == null && isChildFirst(name)) {
                try {
                    loaded = findClass(name)
                } catch (_: ClassNotFoundException) {
                }
            }

            if (loaded == null) {
                loaded = super.loadClass(name, false)
            }

            if (resolve) {
                resolveClass(loaded)
            }

            return loaded
        }
    }

    private fun isChildFirst(name: String): Boolean {
        return name == "dev.nexora.host.HostedMinecraftActivity" ||
            name.startsWith("com.mojang.minecraftpe.") ||
            name.startsWith("com.google.androidgamesdk.")
    }
}
