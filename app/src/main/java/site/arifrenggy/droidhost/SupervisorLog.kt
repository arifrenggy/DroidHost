package site.arifrenggy.droidhost

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Persistent supervisor log (Stage 0 steps 0.6-0.8).
 *
 * Survives app close, service death, and phone restart so the
 * dashboard can show what actually happened during a screen-off or
 * restart test instead of guessing. Capped so it cannot grow forever
 * on a small phone.
 */
object SupervisorLog {
    private const val FILE_NAME = "supervisor.log"
    private const val MAX_BYTES = 64 * 1024
    private const val KEEP_BYTES = 32 * 1024

    @Synchronized
    fun append(context: Context, event: String) {
        runCatching {
            val file = File(context.filesDir, FILE_NAME)
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(Date())
            file.appendText("$stamp  $event\n")
            if (file.length() > MAX_BYTES) {
                val bytes = file.readBytes()
                val tail = String(
                    bytes,
                    maxOf(0, bytes.size - KEEP_BYTES),
                    minOf(KEEP_BYTES, bytes.size),
                    Charsets.UTF_8,
                ).substringAfter('\n', "")
                file.writeText(tail)
            }
        }
    }

    /** Last [lines] log lines, oldest first. Empty if no log yet. */
    fun tail(context: Context, lines: Int = 30): String = runCatching {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) {
            ""
        } else {
            file.readLines().takeLast(lines).joinToString("\n")
        }
    }.getOrDefault("")
}
