package site.arifrenggy.droidhost

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Deployment history per project, Railway-style but honest: a
 * "deployment" here is a start/redeploy/restart of the project
 * process on this phone, recorded with time and outcome. There is
 * no cloud build, region, or scaling behind it.
 */
object DeploymentManager {

    data class Deployment(
        val project: String,
        val action: String,
        val status: String,
        val atMillis: Long,
        val detail: String,
    )

    private const val PREFS = "droidhost_deployments"
    private const val KEY = "deployments_json"
    private const val MAX_KEPT = 100

    fun record(
        context: Context,
        project: String,
        action: String,
        status: String,
        detail: String = "",
    ) {
        val entries = listAll(context).toMutableList()
        entries.add(
            0,
            Deployment(
                project, action, status,
                System.currentTimeMillis(), detail,
            ),
        )
        save(context, entries.take(MAX_KEPT))
    }

    fun forProject(context: Context, project: String): List<Deployment> =
        listAll(context).filter { it.project == project }

    fun listAll(context: Context): List<Deployment> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "[]") ?: "[]"
        val array = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        return (0 until array.length()).mapNotNull { i ->
            val obj = array.optJSONObject(i) ?: return@mapNotNull null
            Deployment(
                obj.optString("project"),
                obj.optString("action"),
                obj.optString("status"),
                obj.optLong("at"),
                obj.optString("detail"),
            )
        }.filter { it.project.isNotBlank() }
    }

    private fun save(context: Context, entries: List<Deployment>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("project", entry.project)
                    .put("action", entry.action)
                    .put("status", entry.status)
                    .put("at", entry.atMillis)
                    .put("detail", entry.detail)
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, array.toString()).apply()
    }
}
