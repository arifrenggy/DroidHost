package site.arifrenggy.droidhost

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Registry of databases the user created, shown as a list on the
 * Database page. The database servers themselves (MariaDB,
 * PostgreSQL) are installed from the Dashboard; SQLite files live in
 * /root/databases. Passwords are never stored here.
 */
object DatabaseManager {

    data class DbEntry(
        val type: String,
        val name: String,
        val user: String,
        val port: Int,
    )

    private const val PREFS = "droidhost_databases"
    private const val KEY = "databases_json"
    val TYPES = listOf("SQLite", "MariaDB", "PostgreSQL")

    fun defaultPort(type: String): Int = when (type) {
        "MariaDB" -> 3306
        "PostgreSQL" -> 5432
        else -> 0
    }

    fun list(context: Context): List<DbEntry> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "[]") ?: "[]"
        val array = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        return (0 until array.length()).mapNotNull { i ->
            val obj = array.optJSONObject(i) ?: return@mapNotNull null
            DbEntry(
                obj.optString("type"),
                obj.optString("name"),
                obj.optString("user"),
                obj.optInt("port"),
            )
        }.filter { it.name.isNotBlank() }
    }

    private fun save(context: Context, entries: List<DbEntry>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("type", entry.type)
                    .put("name", entry.name)
                    .put("user", entry.user)
                    .put("port", entry.port)
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, array.toString()).apply()
    }

    fun register(context: Context, entry: DbEntry) {
        val entries = list(context).filterNot {
            it.type == entry.type && it.name == entry.name
        }
        save(context, entries + entry)
    }

    fun unregister(context: Context, entry: DbEntry) {
        save(
            context,
            list(context).filterNot {
                it.type == entry.type && it.name == entry.name
            },
        )
    }

    fun isValidName(name: String): Boolean =
        name.matches(Regex("[a-z][a-z0-9_]{0,40}"))

    /** Shell command that creates the database (and user). */
    fun createCommand(entry: DbEntry, password: String): String {
        val pass = password.replace("'", "").replace("\\", "")
        return when (entry.type) {
            "SQLite" ->
                "mkdir -p /root/databases && python3 -c \"import sqlite3; " +
                    "sqlite3.connect('/root/databases/${entry.name}.db')" +
                    ".close(); print('created /root/databases/" +
                    "${entry.name}.db')\""
            "MariaDB" ->
                "mysql -e \"CREATE DATABASE IF NOT EXISTS ${entry.name}; " +
                    "CREATE USER IF NOT EXISTS '${entry.user}'@'localhost' " +
                    "IDENTIFIED BY '$pass'; GRANT ALL ON ${entry.name}.* " +
                    "TO '${entry.user}'@'localhost'; FLUSH PRIVILEGES;\" " +
                    "&& echo created"
            else ->
                "su postgres -c \"psql -c \\\"CREATE USER ${entry.user} " +
                    "WITH PASSWORD '$pass';\\\" -c \\\"CREATE DATABASE " +
                    "${entry.name} OWNER ${entry.user};\\\"\" && echo created"
        }
    }

    fun startCommand(type: String): String = when (type) {
        "MariaDB" ->
            "mkdir -p /run/mysqld && chown mysql:mysql /run/mysqld; " +
                "(mysqld_safe --user=mysql >/root/mariadb.log 2>&1 &) ; " +
                "sleep 5; mysqladmin ping || tail -20 /root/mariadb.log"
        "PostgreSQL" ->
            "su postgres -c '/usr/lib/postgresql/*/bin/pg_ctl " +
                "-D /etc/postgresql/*/main -l /tmp/postgres.log start' " +
                "|| service postgresql start || tail -20 /tmp/postgres.log"
        else -> "echo 'SQLite needs no server; the file is the database.'"
    }

    fun stopCommand(type: String): String = when (type) {
        "MariaDB" -> "mysqladmin shutdown; echo stopped"
        "PostgreSQL" ->
            "su postgres -c '/usr/lib/postgresql/*/bin/pg_ctl " +
                "-D /etc/postgresql/*/main stop' " +
                "|| service postgresql stop; echo stopped"
        else -> "echo 'SQLite needs no server to stop.'"
    }

    fun exportCommand(entry: DbEntry): String = when (entry.type) {
        "SQLite" ->
            "mkdir -p /root/backups && cp /root/databases/${entry.name}.db " +
                "/root/backups/${entry.name}.db && " +
                "ls -lh /root/backups/${entry.name}.db"
        "MariaDB" ->
            "mkdir -p /root/backups && mysqldump ${entry.name} " +
                "> /root/backups/${entry.name}.sql && " +
                "ls -lh /root/backups/${entry.name}.sql"
        else ->
            "mkdir -p /root/backups && su postgres -c " +
                "\"pg_dump ${entry.name}\" > /root/backups/${entry.name}-pg.sql" +
                " && ls -lh /root/backups/${entry.name}-pg.sql"
    }

    fun importCommand(entry: DbEntry): String = when (entry.type) {
        "SQLite" ->
            "cp /root/backups/${entry.name}.db " +
                "/root/databases/${entry.name}.db && echo imported"
        "MariaDB" -> "mysql ${entry.name} < /root/backups/${entry.name}.sql " +
            "&& echo imported"
        else ->
            "su postgres -c \"psql ${entry.name}\" " +
                "< /root/backups/${entry.name}-pg.sql && echo imported"
    }

    fun deleteCommand(entry: DbEntry): String = when (entry.type) {
        "SQLite" -> "rm -f /root/databases/${entry.name}.db && echo deleted"
        "MariaDB" ->
            "mysql -e \"DROP DATABASE IF EXISTS ${entry.name}; " +
                "DROP USER IF EXISTS '${entry.user}'@'localhost';\" " +
                "&& echo deleted"
        else ->
            "su postgres -c \"psql -c \\\"DROP DATABASE IF EXISTS " +
                "${entry.name};\\\" -c \\\"DROP USER IF EXISTS " +
                "${entry.user};\\\"\" && echo deleted"
    }

    /** apt install command for a database server, user-tapped only. */
    fun installCommand(type: String): String = when (type) {
        "SQLite" ->
            "apt-get update && DEBIAN_FRONTEND=noninteractive " +
                "apt-get install -y sqlite3 python3"
        "MariaDB" ->
            "apt-get update && DEBIAN_FRONTEND=noninteractive " +
                "apt-get install -y mariadb-server && " +
                "mkdir -p /run/mysqld && chown mysql:mysql /run/mysqld && " +
                "echo MariaDB installed"
        else ->
            "apt-get update && DEBIAN_FRONTEND=noninteractive " +
                "apt-get install -y postgresql && echo PostgreSQL installed"
    }
}
