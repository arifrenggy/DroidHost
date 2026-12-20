package site.arifrenggy.droidhost

import android.content.Context
import java.io.BufferedWriter
import java.io.OutputStreamWriter

/**
 * The Ubuntu foundation session.
 *
 * After Ubuntu is installed, opening DroidHost starts PRoot in the
 * background automatically: one long-lived Ubuntu shell process that
 * the Terminal page talks to. cd, exported variables, and shell
 * history therefore persist between commands, like Termux. The
 * foreground service keeps Android from killing it while the screen
 * is off; the supervisor log records it honestly if it dies anyway.
 */
object UbuntuSession {

    @Volatile
    private var process: Process? = null

    @Volatile
    private var writer: BufferedWriter? = null

    private val outputLock = Any()
    private val outputBuffer = StringBuilder()
    private val listeners = mutableSetOf<(String) -> Unit>()

    val isRunning: Boolean
        get() = process?.isAlive == true

    fun addListener(listener: (String) -> Unit) {
        synchronized(listeners) { listeners.add(listener) }
    }

    fun removeListener(listener: (String) -> Unit) {
        synchronized(listeners) { listeners.remove(listener) }
    }

    fun transcript(): String = synchronized(outputLock) { outputBuffer.toString() }

    fun clearTranscript() {
        synchronized(outputLock) { outputBuffer.setLength(0) }
    }

    /**
     * Start the background Ubuntu shell if needed. Returns true when
     * a session is alive afterwards. Safe to call on every app open.
     */
    @Synchronized
    fun ensureStarted(context: Context): Boolean {
        if (isRunning) return true
        if (!RootfsManager.isInstalled(context)) return false
        return try {
            // A read/eval loop keeps one shell (cd and env persist)
            // without needing a pseudo-terminal. Each command's exit
            // code is reported back on its own line.
            val script = """
                export PS1=''
                echo "Ubuntu ready. Type help or a command."
                while IFS= read -r __dh_line; do
                  eval "${'$'}__dh_line"
                  __dh_code=${'$'}?
                  if [ ${'$'}__dh_code -ne 0 ]; then
                    echo "[exit ${'$'}__dh_code]"
                  fi
                  echo "__DROIDHOST_PROMPT__${'$'}(pwd)"
                done
            """.trimIndent()
            val started = UbuntuRunner.processBuilder(
                context.applicationContext,
                listOf("/bin/sh", "-c", script),
            ).start()
            process = started
            writer = BufferedWriter(OutputStreamWriter(started.outputStream))
            Thread {
                runCatching {
                    started.inputStream.bufferedReader().forEachLine { line ->
                        append(line)
                    }
                }
                append("(Ubuntu session ended)")
                synchronized(this@UbuntuSession) {
                    if (process === started) {
                        process = null
                        writer = null
                    }
                }
            }.apply { isDaemon = true; start() }
            true
        } catch (error: Exception) {
            append(
                "Could not start Ubuntu: " +
                    "${error.javaClass.simpleName}: ${error.message}"
            )
            false
        }
    }

    /** Send one command line to the shell. Starts it if needed. */
    fun send(context: Context, command: String): Boolean {
        if (!ensureStarted(context)) return false
        val current = writer ?: return false
        return try {
            synchronized(current) {
                current.write(command)
                current.newLine()
                current.flush()
            }
            true
        } catch (error: Exception) {
            append("Could not send command: ${error.message}")
            false
        }
    }

    /** Ctrl+C: interrupt whatever the shell is running. */
    fun interrupt(): Boolean {
        val current = process ?: return false
        return ProcessTree.signalTree(current, ProcessTree.SIGINT)
    }

    fun stop() {
        val current = process
        process = null
        writer = null
        current?.destroyForcibly()
    }

    private fun append(line: String) {
        synchronized(outputLock) {
            outputBuffer.appendLine(line)
            if (outputBuffer.length > 60_000) {
                outputBuffer.delete(0, outputBuffer.length - 60_000)
            }
        }
        val copy = synchronized(listeners) { listeners.toList() }
        copy.forEach { runCatching { it(line) } }
    }
}
