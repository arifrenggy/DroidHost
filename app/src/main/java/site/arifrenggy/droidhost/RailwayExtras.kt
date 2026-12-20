package site.arifrenggy.droidhost

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Railway concepts adapted honestly to one Android phone:
 * shared variables, scheduled (cron) jobs, an activity log, and
 * project config import/export. All state is local; nothing here
 * talks to Railway or any cloud account.
 */
object SharedVariables {
    private const val PREFS = "droidhost_shared_vars"
    private const val KEY = "vars"

    fun get(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "") ?: ""

    fun set(context: Context, value: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, value).apply()
        ActivityLog.record(context, "shared variables updated")
    }
}

object ActivityLog {
    private const val PREFS = "droidhost_activity"
    private const val KEY = "entries"
    private const val MAX = 200

    data class Entry(val atMillis: Long, val text: String)

    fun record(context: Context, text: String) {
        val entries = list(context).toMutableList()
        entries.add(0, Entry(System.currentTimeMillis(), text))
        val array = JSONArray()
        entries.take(MAX).forEach {
            array.put(JSONObject().put("at", it.atMillis).put("text", it.text))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, array.toString()).apply()
    }

    fun list(context: Context): List<Entry> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "[]") ?: "[]"
        val array = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        return (0 until array.length()).mapNotNull { i ->
            val obj = array.optJSONObject(i) ?: return@mapNotNull null
            Entry(obj.optLong("at"), obj.optString("text"))
        }.filter { it.text.isNotBlank() }
    }
}

object CronJobs {
    data class Job(
        val name: String,
        val command: String,
        val intervalMinutes: Int,
        val enabled: Boolean = true,
        val lastRunMillis: Long = 0,
        val lastResult: String = "",
    )

    private const val PREFS = "droidhost_cron"
    private const val KEY = "jobs"

    fun list(context: Context): List<Job> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "[]") ?: "[]"
        val array = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            Job(
                o.optString("name"), o.optString("command"),
                o.optInt("interval", 60), o.optBoolean("enabled", true),
                o.optLong("lastRun"), o.optString("lastResult"),
            )
        }.filter { it.name.isNotBlank() }
    }

    private fun save(context: Context, jobs: List<Job>) {
        val array = JSONArray()
        jobs.forEach {
            array.put(
                JSONObject().put("name", it.name)
                    .put("command", it.command)
                    .put("interval", it.intervalMinutes)
                    .put("enabled", it.enabled)
                    .put("lastRun", it.lastRunMillis)
                    .put("lastResult", it.lastResult)
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, array.toString()).apply()
    }

    fun upsert(context: Context, job: Job): String? {
        if (job.name.isBlank()) return "Give the job a name."
        if (job.command.isBlank()) return "Enter the command to run."
        if (job.intervalMinutes < 5) {
            return "Interval must be at least 5 minutes on a phone."
        }
        save(context, list(context).filter { it.name != job.name } + job)
        ActivityLog.record(context, "cron job \"${job.name}\" saved")
        return null
    }

    fun delete(context: Context, name: String) {
        save(context, list(context).filter { it.name != name })
        ActivityLog.record(context, "cron job \"$name\" deleted")
    }

    /**
     * Run due jobs. Called from the foreground-service supervisor
     * tick, so jobs run only while DroidHost's service is alive —
     * stated honestly in the UI. Android may still kill the app.
     */
    fun runDue(context: Context) {
        if (!RootfsManager.isInstalled(context)) return
        val now = System.currentTimeMillis()
        list(context).filter { job ->
            job.enabled &&
                now - job.lastRunMillis >= job.intervalMinutes * 60_000L
        }.forEach { job ->
            val result = UbuntuRunner.run(
                context, listOf("/bin/sh", "-c", job.command),
                timeoutSeconds = 120,
            )
            val summary = "exit ${result.exitCode}" +
                if (result.timedOut) " (timed out)" else ""
            save(
                context,
                list(context).map {
                    if (it.name == job.name) {
                        it.copy(lastRunMillis = now, lastResult = summary)
                    } else it
                },
            )
            ActivityLog.record(
                context, "cron \"${job.name}\" ran: $summary",
            )
        }
    }
}

object ProjectConfig {
    /** Export services/databases/shared vars/cron as JSON text. */
    fun export(context: Context): String {
        val root = JSONObject()
        root.put("droidhost", 1)
        root.put("sharedVariables", SharedVariables.get(context))
        val services = JSONArray()
        AppManager.listApps(context).forEach { app ->
            services.put(
                JSONObject().put("name", app.name).put("type", app.type)
                    .put("port", app.port).put("command", app.command)
                    // Sealed values never leave the phone.
                    .put(
                        "env",
                        Variables.stripSealed(
                            app.env,
                            Variables.sealedKeys(context, app.name),
                        ),
                    )
                    .put("database", app.database)
                    .put("domain", app.domain)
                    .put("autoStart", app.autoStart)
                    .put("environment", app.environment)
                    .put("healthcheckPath", app.healthcheckPath)
                    .put("restartPolicy", app.restartPolicy)
            )
        }
        root.put("services", services)
        val databases = JSONArray()
        DatabaseManager.list(context).forEach { db ->
            databases.put(
                JSONObject().put("type", db.type).put("name", db.name)
                    .put("user", db.user).put("port", db.port)
            )
        }
        root.put("databases", databases)
        val cron = JSONArray()
        CronJobs.list(context).forEach { job ->
            cron.put(
                JSONObject().put("name", job.name)
                    .put("command", job.command)
                    .put("intervalMinutes", job.intervalMinutes)
                    .put("enabled", job.enabled)
            )
        }
        root.put("cronJobs", cron)
        return root.toString(2)
    }

    /** Import config JSON; existing names are skipped, never overwritten. */
    fun import(context: Context, text: String): String {
        val root = runCatching { JSONObject(text) }.getOrNull()
            ?: return "That file is not DroidHost config JSON."
        var services = 0
        var databases = 0
        var jobs = 0
        root.optJSONArray("services")?.let { array ->
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val error = AppManager.createApp(
                    context, o.optString("name"), o.optString("type"),
                    o.optInt("port"), o.optString("command"),
                    o.optString("env"),
                    database = o.optString("database"),
                    domain = o.optString("domain"),
                    autoStart = o.optBoolean("autoStart"),
                    source = "empty",
                )
                if (error == null) services++
            }
        }
        root.optJSONArray("databases")?.let { array ->
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val entry = DatabaseManager.DbEntry(
                    o.optString("type"), o.optString("name"),
                    o.optString("user"), o.optInt("port"),
                )
                if (entry.name.isNotBlank()) {
                    DatabaseManager.register(context, entry)
                    databases++
                }
            }
        }
        root.optJSONArray("cronJobs")?.let { array ->
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val error = CronJobs.upsert(
                    context,
                    CronJobs.Job(
                        o.optString("name"), o.optString("command"),
                        o.optInt("intervalMinutes", 60),
                        o.optBoolean("enabled", true),
                    ),
                )
                if (error == null) jobs++
            }
        }
        root.optString("sharedVariables").takeIf { it.isNotBlank() }
            ?.let { SharedVariables.set(context, it) }
        ActivityLog.record(
            context,
            "config imported: $services service(s), " +
                "$databases database(s), $jobs cron job(s)",
        )
        return "Imported $services service(s), $databases " +
            "database(s), $jobs cron job(s). Existing names " +
            "were skipped. Database servers and files are not " +
            "in the config; create/install them separately."
    }
}
