package site.arifrenggy.droidhost

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Stage 0 step 0.2 probe.
 *
 * PRoot and its loader are expected as native libraries so Android extracts
 * them into nativeLibraryDir, the location modern Android allows executing.
 * This probe never downloads code and never opens a network server.
 */
object ProotProbe {
    data class Result(
        val prootPath: String,
        val loaderPath: String,
        val prootPresent: Boolean,
        val loaderPresent: Boolean,
        val exitCode: Int?,
        val output: String,
    ) {
        fun render(): String = buildString {
            appendLine("PRoot path: $prootPath")
            appendLine("PRoot present: $prootPresent")
            appendLine("Loader path: $loaderPath")
            appendLine("Loader present: $loaderPresent")
            appendLine("Exit code: ${exitCode?.toString() ?: "not run"}")
            appendLine("Output:")
            append(output.ifBlank { "(empty)" })
        }.trimEnd()
    }

    fun run(context: Context): Result {
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val proot = File(nativeDir, "libproot.so")
        val loader = File(nativeDir, "libproot-loader.so")

        if (!proot.exists()) {
            return Result(
                prootPath = proot.absolutePath,
                loaderPath = loader.absolutePath,
                prootPresent = false,
                loaderPresent = loader.exists(),
                exitCode = null,
                output = "PRoot binary is not bundled in this build yet. " +
                    "See docs/PROOT-AUDIT.md for the blocker and next step.",
            )
        }

        return try {
            val process = ProcessBuilder(proot.absolutePath, "--version")
                .redirectErrorStream(true)
                .apply {
                    environment()["PROOT_LOADER"] = loader.absolutePath
                    environment()["PROOT_TMP_DIR"] = File(context.cacheDir, "proot-tmp").apply {
                        mkdirs()
                    }.absolutePath
                }
                .start()
            val finished = process.waitFor(10, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                Result(
                    proot.absolutePath,
                    loader.absolutePath,
                    true,
                    loader.exists(),
                    null,
                    "PRoot probe timed out after 10 seconds and was stopped.",
                )
            } else {
                val output = process.inputStream.bufferedReader().use { it.readText() }
                Result(
                    proot.absolutePath,
                    loader.absolutePath,
                    true,
                    loader.exists(),
                    process.exitValue(),
                    output.trim(),
                )
            }
        } catch (error: Exception) {
            Result(
                proot.absolutePath,
                loader.absolutePath,
                true,
                loader.exists(),
                null,
                "PRoot probe failed: ${error.javaClass.simpleName}: ${error.message}",
            )
        }
    }
}
