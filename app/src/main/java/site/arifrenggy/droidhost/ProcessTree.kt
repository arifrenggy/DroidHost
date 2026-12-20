package site.arifrenggy.droidhost

import java.io.File

/**
 * Signals a whole host process tree (PRoot plus its guest children).
 *
 * Used for a real project Pause (SIGSTOP/SIGCONT) and terminal
 * Ctrl+C (SIGINT). PIDs come from /proc parent links, so it works
 * without a terminal or root. Only our own app's processes are
 * signalled; Android would refuse others anyway.
 */
object ProcessTree {

    const val SIGINT = 2
    const val SIGSTOP = 19
    const val SIGCONT = 18

    /** Host PID of a Process, via the libcore implementation field. */
    fun pidOf(process: Process): Int? {
        val fields = listOf("pid")
        for (name in fields) {
            val value = runCatching {
                val field = process.javaClass.getDeclaredField(name)
                field.isAccessible = true
                field.getInt(process)
            }.getOrNull()
            if (value != null && value > 0) return value
        }
        return null
    }

    /** Root PID plus every descendant, deepest first. */
    fun treePids(rootPid: Int): List<Int> {
        val parents = mutableMapOf<Int, Int>()
        File("/proc").listFiles()?.forEach { entry ->
            val pid = entry.name.toIntOrNull() ?: return@forEach
            val stat = runCatching {
                File(entry, "stat").readText()
            }.getOrNull() ?: return@forEach
            // stat: pid (comm) state ppid ... comm may contain spaces.
            val close = stat.lastIndexOf(')')
            if (close < 0) return@forEach
            val rest = stat.substring(close + 2).split(' ')
            val ppid = rest.getOrNull(1)?.toIntOrNull() ?: return@forEach
            parents[pid] = ppid
        }
        val result = mutableListOf<Int>()
        val queue = ArrayDeque(listOf(rootPid))
        val seen = mutableSetOf(rootPid)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            result.add(current)
            parents.forEach { (pid, ppid) ->
                if (ppid == current && seen.add(pid)) queue.add(pid)
            }
        }
        return result.reversed()
    }

    data class Metrics(val rssKb: Long, val cpuSeconds: Double)

    /**
     * Real per-service metrics from /proc: resident memory summed
     * over the process tree, and total CPU time consumed. Returns
     * null when the process is gone or /proc is unreadable; the UI
     * then says unavailable instead of inventing numbers.
     */
    fun metrics(process: Process): Metrics? {
        val rootPid = pidOf(process) ?: return null
        var rssKb = 0L
        var cpuTicks = 0L
        var any = false
        treePids(rootPid).forEach { pid ->
            val status = runCatching {
                File("/proc/$pid/status").readText()
            }.getOrNull()
            if (status != null) {
                any = true
                status.lineSequence().forEach { line ->
                    if (line.startsWith("VmRSS:")) {
                        rssKb += line.filter { it.isDigit() }
                            .toLongOrNull() ?: 0L
                    }
                }
            }
            val stat = runCatching {
                File("/proc/$pid/stat").readText()
            }.getOrNull()
            if (stat != null) {
                val close = stat.lastIndexOf(')')
                if (close >= 0) {
                    val rest = stat.substring(close + 2).split(' ')
                    // utime/stime are fields 14/15 overall, index
                    // 11/12 after comm+state are removed.
                    cpuTicks += (rest.getOrNull(11)?.toLongOrNull() ?: 0L) +
                        (rest.getOrNull(12)?.toLongOrNull() ?: 0L)
                }
            }
        }
        if (!any) return null
        // USER_HZ is 100 on Android/Linux ARM64.
        return Metrics(rssKb, cpuTicks / 100.0)
    }

    /** Send [signal] to the process and all its descendants. */
    fun signalTree(process: Process, signal: Int): Boolean {
        val rootPid = pidOf(process) ?: return false
        var sent = false
        treePids(rootPid).forEach { pid ->
            runCatching {
                android.os.Process.sendSignal(pid, signal)
                sent = true
            }
        }
        return sent
    }
}
