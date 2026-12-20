package site.arifrenggy.droidhost

import android.content.Context

object ServerState {
    private const val PREFS = "droidhost_stage0"
    private const val KEY_RUNNING = "service_running"
    private const val KEY_AUTOSTART = "autostart_enabled"
    private const val KEY_WEB_RUNNING = "web_running"
    private const val KEY_WEB_LOG = "web_log"
    private const val KEY_WEB_PORT = "web_port"
    // Supervisor (0.6-0.8). DESIRED is user intent, kept separate from
    // the observed WEB_RUNNING so a deliberately stopped server is
    // never revived after a restart, and a dead one is not hidden.
    private const val KEY_WEB_DESIRED = "web_desired_running"
    private const val KEY_WEB_STARTED_AT = "web_started_at_ms"
    private const val KEY_WEB_LAST_CHECK_AT = "web_last_check_at_ms"
    private const val KEY_WEB_LAST_CHECK_OK = "web_last_check_ok"
    private const val KEY_WEB_RESTART_COUNT = "web_restart_count"
    private const val KEY_WEB_DEATH_REASON = "web_last_death_reason"
    private const val KEY_RECOVERY_RESULT = "last_recovery_result"

    fun isRunning(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_RUNNING, false)

    fun setRunning(context: Context, running: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_RUNNING, running)
            .apply()
    }

    fun isAutostartEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTOSTART, true)

    fun setAutostartEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTOSTART, enabled)
            .apply()
    }

    fun isWebRunning(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_WEB_RUNNING, false)

    fun setWebRunning(context: Context, running: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_WEB_RUNNING, running)
            .apply()
    }

    fun webLog(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_WEB_LOG, "") ?: ""

    /** Port the web server actually uses; may differ from 8080 on conflict. */
    fun webPort(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_WEB_PORT, WebServer.PORT)

    fun setWebPort(context: Context, port: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_WEB_PORT, port)
            .apply()
    }

    fun isWebDesired(context: Context): Boolean =
        prefs(context).getBoolean(KEY_WEB_DESIRED, false)

    fun setWebDesired(context: Context, desired: Boolean) {
        prefs(context).edit().putBoolean(KEY_WEB_DESIRED, desired).apply()
    }

    fun webStartedAt(context: Context): Long =
        prefs(context).getLong(KEY_WEB_STARTED_AT, 0L)

    fun setWebStartedAt(context: Context, atMs: Long) {
        prefs(context).edit().putLong(KEY_WEB_STARTED_AT, atMs).apply()
    }

    fun webLastCheckAt(context: Context): Long =
        prefs(context).getLong(KEY_WEB_LAST_CHECK_AT, 0L)

    fun webLastCheckOk(context: Context): Boolean =
        prefs(context).getBoolean(KEY_WEB_LAST_CHECK_OK, false)

    fun setWebLastCheck(context: Context, atMs: Long, ok: Boolean) {
        prefs(context).edit()
            .putLong(KEY_WEB_LAST_CHECK_AT, atMs)
            .putBoolean(KEY_WEB_LAST_CHECK_OK, ok)
            .apply()
    }

    fun webRestartCount(context: Context): Int =
        prefs(context).getInt(KEY_WEB_RESTART_COUNT, 0)

    fun incrementWebRestartCount(context: Context): Int {
        val next = webRestartCount(context) + 1
        prefs(context).edit().putInt(KEY_WEB_RESTART_COUNT, next).apply()
        return next
    }

    fun webDeathReason(context: Context): String =
        prefs(context).getString(KEY_WEB_DEATH_REASON, "") ?: ""

    fun setWebDeathReason(context: Context, reason: String) {
        prefs(context).edit().putString(KEY_WEB_DEATH_REASON, reason).apply()
    }

    fun recoveryResult(context: Context): String =
        prefs(context).getString(KEY_RECOVERY_RESULT, "") ?: ""

    fun setRecoveryResult(context: Context, result: String) {
        prefs(context).edit().putString(KEY_RECOVERY_RESULT, result).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun setWebLog(context: Context, log: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_WEB_LOG, log.takeLast(4_000))
            .apply()
    }
}
