package site.arifrenggy.droidhost

import android.content.Context
import java.io.File

/**
 * Static websites stored inside Ubuntu at /var/www/<name>.
 *
 * One site is served at a time on the local web port (selected site);
 * the health endpoint still answers as DroidHost regardless of which
 * site is selected, so supervision keeps working.
 */
object SiteManager {
    private const val PREFS = "droidhost_sites"
    private const val KEY_SELECTED = "selected_site"
    private val NAME_PATTERN = Regex("[a-z0-9][a-z0-9-]{0,40}")

    fun isValidName(name: String): Boolean = NAME_PATTERN.matches(name)

    fun sitesDir(context: Context): File =
        File(RootfsManager.rootfsDir(context), "var/www")

    fun siteDir(context: Context, name: String): File =
        File(sitesDir(context), name)

    fun guestDocroot(name: String?): String =
        if (name.isNullOrBlank()) "" else "/var/www/$name"

    fun listSites(context: Context): List<String> =
        sitesDir(context).listFiles()
            ?.filter { it.isDirectory && isValidName(it.name) }
            ?.map { it.name }
            ?.sorted()
            ?: emptyList()

    /** Create a site with a starter index.html. Returns error or null. */
    fun createSite(context: Context, rawName: String): String? {
        val name = rawName.trim().lowercase()
        if (!isValidName(name)) {
            return "Use lowercase letters, numbers, and dashes only " +
                "(for example: my-site)."
        }
        val dir = siteDir(context, name)
        if (dir.exists()) return "A site named \"$name\" already exists."
        if (!dir.mkdirs()) return "Could not create the site folder."
        File(dir, "index.html").writeText(template(name))
        return null
    }

    fun readIndex(context: Context, name: String): String =
        runCatching {
            File(siteDir(context, name), "index.html").readText()
        }.getOrDefault("")

    fun writeIndex(context: Context, name: String, html: String): Boolean =
        runCatching {
            siteDir(context, name).mkdirs()
            File(siteDir(context, name), "index.html").writeText(html)
            true
        }.getOrDefault(false)

    fun deleteSite(context: Context, name: String): Boolean {
        if (!isValidName(name)) return false
        val deleted = runCatching {
            siteDir(context, name).deleteRecursively()
        }.getOrDefault(false)
        if (deleted && selectedSite(context) == name) {
            setSelectedSite(context, null)
        }
        return deleted
    }

    fun selectedSite(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SELECTED, null)
            ?.takeIf { it.isNotBlank() && siteDir(context, it).isDirectory }

    fun setSelectedSite(context: Context, name: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SELECTED, name ?: "")
            .apply()
    }

    private fun template(name: String): String = """
        <!doctype html>
        <html lang="en">
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width, initial-scale=1">
          <title>$name</title>
          <style>
            body { font-family: sans-serif; margin: 2rem; line-height: 1.5; }
          </style>
        </head>
        <body>
          <h1>$name</h1>
          <p>This static website is served by DroidHost from an Android phone.</p>
          <p>Edit index.html in the DroidHost app to make it yours.</p>
        </body>
        </html>
    """.trimIndent() + "\n"
}
