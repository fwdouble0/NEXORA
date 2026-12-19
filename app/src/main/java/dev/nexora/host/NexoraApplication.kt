package dev.nexora.host

import android.app.Application
import android.content.pm.PackageManager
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
            val gameInfo = packageManager.getApplicationInfo(
                MC_PACKAGE,
                PackageManager.GET_META_DATA
            )

            val ownInfo = applicationInfo
            val dexPaths = ArrayList<String>()

            dexPaths += ownInfo.sourceDir
            ownInfo.splitSourceDirs?.let { dexPaths.addAll(it) }

            dexPaths += gameInfo.sourceDir
            gameInfo.splitSourceDirs?.let { dexPaths.addAll(it) }

            dexPaths.distinct().forEach { path ->
                require(File(path).isFile) {
                    "APK file unavailable: $path"
                }
            }

            val nativePaths = listOfNotNull(
                File(
                    filesDir,
                    "nexora/staging/arm64-v8a"
                ).absolutePath,
                ownInfo.nativeLibraryDir,
                gameInfo.nativeLibraryDir
            ).distinct().joinToString(File.pathSeparator)

            val optimized = File(
                codeCacheDir,
                "nexora-game-dex"
            ).apply {
                mkdirs()
            }

            require(optimized.isDirectory) {
                "Cannot create optimized DEX directory"
            }

            val loader = NexoraGameClassLoader(
                dexPaths.distinct().joinToString(File.pathSeparator),
                optimized.absolutePath,
                nativePaths,
                classLoader!!
            )

            gameClassLoader = loader

            Log.i(TAG, "NEXORA classloader created")
            Log.i(TAG, "DEX paths: ${dexPaths.size}")
            Log.i(TAG, "Native paths: $nativePaths")

            val gameActivity = loader.loadClass(
                "com.mojang.minecraftpe.MainActivity"
            )

            require(gameActivity.classLoader === loader) {
                "Minecraft MainActivity was not loaded by NexoraGameClassLoader"
            }

            val hostedActivity = loader.loadClass(
                HOSTED_ACTIVITY
            )

            require(hostedActivity.classLoader === loader) {
                "HostedMinecraftActivity was not loaded by NexoraGameClassLoader"
            }

            val bridgeClass = loader.loadClass(
                NATIVE_BRIDGE
            )

            require(bridgeClass.classLoader === loader) {
                "GameProcessNativeLoader was not loaded by NexoraGameClassLoader"
            }

            require(
                bridgeClass.getMethod(
                    "load",
                    Array<String>::class.java
                ) != null
            ) {
                "Native loader bridge method is missing"
            }

            Log.i(
                TAG,
                "Minecraft MainActivity classloader verified"
            )
            Log.i(
                TAG,
                "HostedMinecraftActivity classloader verified"
            )
            Log.i(
                TAG,
                "GameProcessNativeLoader classloader verified"
            )

            classLoaderError = null

        } catch (t: Throwable) {
            gameClassLoader = null

            val writer = StringWriter()
            t.printStackTrace(PrintWriter(writer))

            classLoaderError = writer.toString()

            Log.e(
                TAG,
                "Minecraft classloader initialization failed",
                t
            )
        }
    }

    companion object {
        private const val TAG = "NEXORA-CLASSLOADER"

        const val MC_PACKAGE = "com.mojang.minecraftpe"

        const val NATIVE_BRIDGE =
            "dev.nexora.host.GameProcessNativeLoader"

        private const val HOSTED_ACTIVITY =
            "dev.nexora.host.HostedMinecraftActivity"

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
                    // Fall back to parent classloader.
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
            name == "dev.nexora.host.GameProcessNativeLoader" ||
            name.startsWith("com.mojang.minecraftpe.") ||
            name.startsWith("com.google.androidgamesdk.")
    }
}
