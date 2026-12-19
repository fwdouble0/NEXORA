
package dev.nexora.host

import android.app.Application
import android.content.Context
import android.util.Log
import dalvik.system.DexClassLoader
import java.io.File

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
            ownInfo.splitSourceDirs?.let {
                dexPaths.addAll(it)
            }

            dexPaths += gameInfo.sourceDir
            gameInfo.splitSourceDirs?.let {
                dexPaths.addAll(it)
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

            gameClassLoader = NexoraGameClassLoader(
                dexPaths.distinct().joinToString(File.pathSeparator),
                optimized.absolutePath,
                nativePaths,
                classLoader!!
            )

            Log.i(
                TAG,
                "Minecraft code paths prepared: ${dexPaths.size}"
            )

            Log.i(
                TAG,
                "NEXORA game classloader ready"
            )

        } catch (t: Throwable) {

            gameClassLoader = null

            Log.e(
                TAG,
                "Could not prepare Minecraft classloader",
                t
            )
        }
    }

    companion object {

        private const val TAG = "NEXORA-HOST"

        const val MC_PACKAGE = "com.mojang.minecraftpe"

        @Volatile
        var instance: NexoraApplication? = null
            private set

        @Volatile
        var gameClassLoader: ClassLoader? = null
            private set
    }
}

/**
 * Loads Minecraft and the hosted entry Activity
 * through one classloader.
 */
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
                    // Continue with parent-first loading.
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
