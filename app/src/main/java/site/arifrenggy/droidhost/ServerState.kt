package site.arifrenggy.droidhost

import android.content.Context

object ServerState {
    private const val PREFS = "droidhost_stage0"
    private const val KEY_RUNNING = "service_running"
    private const val KEY_AUTOSTART = "autostart_enabled"
    private const val KEY_WEB_RUNNING = "web_running"
    private const val KEY_WEB_LOG = "web_log"
    private const val KEY_WEB_PORT = "web_port"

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

    fun setWebLog(context: Context, log: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_WEB_LOG, log.takeLast(4_000))
            .apply()
    }
}
