
package dev.nexora.host

/**
 * Runs System.load from the Minecraft game classloader.
 *
 * This class must be loaded by NexoraGameClassLoader,
 * not by the normal application classloader.
 */
object GameProcessNativeLoader {

    @JvmStatic
    fun load(paths: Array<String>) {
        require(paths.isNotEmpty()) {
            "Native library load list is empty"
        }

        for (path in paths) {
            require(path.isNotBlank()) {
                "Invalid native library path"
            }

            System.load(path)
        }
    }
}
