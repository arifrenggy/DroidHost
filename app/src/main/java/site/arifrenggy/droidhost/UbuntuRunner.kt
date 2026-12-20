package site.arifrenggy.droidhost

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Runs commands inside the Ubuntu rootfs through the bundled PRoot.
 *
 * PRoot and its loader live in nativeLibraryDir (the only place modern
 * Android lets an app execute its own binaries). The guest sees the
 * rootfs as /, with /dev, /proc and /sys bound from Android.
 */
object UbuntuRunner {

    data class CommandResult(
        val exitCode: Int?,
        val output: String,
        val timedOut: Boolean,
    )

    fun prootFile(context: Context): File =
        File(context.applicationInfo.nativeLibraryDir, "libproot.so")

    fun loaderFile(context: Context): File =
        File(context.applicationInfo.nativeLibraryDir, "libproot-loader.so")

    fun buildCommand(context: Context, guestCommand: List<String>): List<String> {
        val rootfs = RootfsManager.rootfsDir(context)
        return listOf(
            prootFile(context).absolutePath,
            "-0", // fake root inside the guest
            "-r", rootfs.absolutePath,
            "-b", "/dev",
            "-b", "/proc",
            "-b", "/sys",
            "-b", "/dev/pts",
            "-w", "/root",
        ) + guestCommand
    }

    fun processBuilder(context: Context, guestCommand: List<String>): ProcessBuilder =
        ProcessBuilder(buildCommand(context, guestCommand))
            .redirectErrorStream(true)
            .apply {
                environment().apply {
                    put("PROOT_LOADER", loaderFile(context).absolutePath)
                    put(
                        "PROOT_TMP_DIR",
                        File(context.cacheDir, "proot-tmp").apply { mkdirs() }.absolutePath,
                    )
                    put("HOME", "/root")
                    put("USER", "root")
                    put("LOGNAME", "root")
                    put(
                        "PATH",
                        "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
                    )
                    put("TERM", "xterm-256color")
                    put("LANG", "C.UTF-8")
                    put("TMPDIR", "/tmp")
                }
            }

    /** Blocking with timeout; call from a background thread. */
    fun run(
        context: Context,
        guestCommand: List<String>,
        timeoutSeconds: Long = 60,
    ): CommandResult {
        if (!RootfsManager.isInstalled(context)) {
            return CommandResult(null, "Ubuntu rootfs is not installed yet.", false)
        }
        if (!prootFile(context).exists()) {
            return CommandResult(null, "PRoot binary is missing from this build.", false)
        }
        return try {
            val process = processBuilder(context, guestCommand).start()
            val output = StringBuilder()
            val reader = Thread {
                runCatching {
                    process.inputStream.bufferedReader().forEachLine { line ->
                        synchronized(output) { output.appendLine(line) }
                    }
                }
            }.apply { isDaemon = true; start() }
            val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                reader.join(2_000)
                CommandResult(
                    null,
                    synchronized(output) { output.toString() }.trim() +
                        "\n(timed out after ${timeoutSeconds}s and was stopped)",
                    true,
                )
            } else {
                reader.join(2_000)
                CommandResult(
                    process.exitValue(),
                    synchronized(output) { output.toString() }.trim(),
                    false,
                )
            }
        } catch (error: Exception) {
            CommandResult(
                null,
                "Could not start Ubuntu command: " +
                    "${error.javaClass.simpleName}: ${error.message}",
                false,
            )
        }
    }

    /** Stage 0 step 0.4: the first Ubuntu commands, honestly reported. */
    fun firstCommands(context: Context): CommandResult {
        val script = """
            echo "== Ubuntu version =="
            grep -E '^(PRETTY_NAME|VERSION)=' /etc/os-release
            echo "== Architecture =="
            uname -m
            echo "== User =="
            id
            echo "== Write/read test =="
            echo "droidhost-stage0-ok" > /root/droidhost-test.txt
            cat /root/droidhost-test.txt
            echo "== Child process =="
            sh -c 'echo child process pid=$$'
            echo "== Done =="
        """.trimIndent()
        return run(context, listOf("/bin/sh", "-c", script), timeoutSeconds = 90)
    }
}
