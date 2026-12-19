
package dev.nexora.host

import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets

object GameProcessNativeLoader {

    @JvmStatic
    fun load(paths: Array<String>, tracePath: String) {
        require(paths.isNotEmpty()) {
            "Native library load list is empty"
        }

        val trace = File(tracePath)
        trace.parentFile?.mkdirs()

        fun checkpoint(message: String) {
            val line = "${System.currentTimeMillis()} | $message\n"

            FileOutputStream(trace, true).use { stream ->
                stream.write(line.toByteArray(StandardCharsets.UTF_8))
                stream.flush()
                stream.fd.sync()
            }
        }

        checkpoint("NATIVE LOADER ENTERED")
        checkpoint("LIBRARY COUNT: ${paths.size}")

        for ((index, path) in paths.withIndex()) {
            require(path.isNotBlank()) {
                "Invalid native library path at index $index"
            }

            val file = File(path)

            checkpoint(
                "LOAD BEGIN ${index + 1}/${paths.size}: ${file.name}"
            )

            require(file.isFile && file.length() > 0L) {
                "Native library missing or empty: $path"
            }

            try {
                System.load(file.absolutePath)

                checkpoint(
                    "LOAD SUCCESS ${index + 1}/${paths.size}: ${file.name}"
                )
            } catch (t: Throwable) {
                checkpoint(
                    "LOAD FAILED ${file.name}: ${t.javaClass.name}: ${t.message}"
                )
                throw t
            }
        }

        checkpoint("ALL NATIVE LIBRARIES LOADED")
    }
}
