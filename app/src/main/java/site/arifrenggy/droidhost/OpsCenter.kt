package site.arifrenggy.droidhost

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * ServerSaku-inspired operations concepts, implemented originally
 * for an on-device server (clean-room: public behavior studied,
 * no code/assets/text copied). Everything here is local to the
 * phone; nothing talks to a VPS or cloud account.
 */
object AuditLog {
    private const val PREFS = "droidhost_audit"
    private const val KEY = "entries"
    private const val MAX = 300

    data class Entry(val atMillis: Long, val action: String, val detail: String)

    fun record(context: Context, action: String, detail: String = "") {
        val entries = list(context).toMutableList()
        entries.add(0, Entry(System.currentTimeMillis(), action, detail))
        val array = JSONArray()
        entries.take(MAX).forEach {
            array.put(
                JSONObject().put("at", it.atMillis)
                    .put("action", it.action).put("detail", it.detail)
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, array.toString()).apply()
    }

    fun list(context: Context): List<Entry> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "[]") ?: "[]"
        val array = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            Entry(o.optLong("at"), o.optString("action"), o.optString("detail"))
        }.filter { it.action.isNotBlank() }
    }
}

object AlertCenter {
    data class Alert(
        val id: String,
        val title: String,
        val detail: String,
        val severity: String,
    )

    private const val PREFS = "droidhost_alerts"

    fun snooze(context: Context, id: String, minutes: Long = 60) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong(id, System.currentTimeMillis() + minutes * 60_000)
            .apply()
        AuditLog.record(context, "alert snoozed", id)
    }

    fun isSnoozed(context: Context, id: String): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(id, 0) > System.currentTimeMillis()

    /** Alerts derived from real local state only. */
    fun current(context: Context): List<Alert> {
        val alerts = mutableListOf<Alert>()
        val device = DeviceInfo.snapshot(context)
        if (!RootfsManager.isInstalled(context)) {
            alerts += Alert(
                "ubuntu-missing", "Ubuntu not installed",
                "Install Ubuntu to start hosting.", "warning",
            )
        }
        if (device.batteryNeedsCare) {
            alerts += Alert(
                "battery", "Battery needs care",
                device.batteryLabel + " · " + device.temperatureLabel +
                    ". Charge and cool the phone.",
                "warning",
            )
        }
        if (!device.batteryOptimizationIgnored) {
            alerts += Alert(
                "battery-opt", "Battery optimization may kill the server",
                "Allow DroidHost to ignore battery optimization.",
                "warning",
            )
        }
        val death = ServerState.webDeathReason(context)
        if (death.isNotBlank()) {
            alerts += Alert(
                "web-death", "Web server died before", death, "error",
            )
        }
        AppManager.listApps(context)
            .filter { it.autoStart && !AppManager.isRunning(it.name) }
            .forEach {
                alerts += Alert(
                    "svc-${it.name}", "Service ${it.name} is stopped",
                    "It is set to auto-start but is not running.",
                    "warning",
                )
            }
        return alerts.filterNot { isSnoozed(context, it.id) }
    }
}

object PhoneDoctor {
    data class Report(val score: Int, val lines: List<String>)

    /** Honest health score from measurable local signals. */
    fun report(context: Context): Report {
        var score = 100
        val lines = mutableListOf<String>()
        val device = DeviceInfo.snapshot(context)
        if (!RootfsManager.isInstalled(context)) {
            score -= 30; lines += "Ubuntu not installed (-30)"
        } else lines += "Ubuntu installed"
        if (!device.batteryOptimizationIgnored) {
            score -= 15; lines += "Battery optimization not ignored (-15)"
        } else lines += "Battery optimization ignored"
        if (device.batteryNeedsCare) {
            score -= 15; lines += "Battery low or hot (-15)"
        } else lines += "Battery and temperature acceptable"
        if (!UbuntuSession.isRunning && RootfsManager.isInstalled(context)) {
            score -= 10; lines += "Ubuntu session not running (-10)"
        }
        val death = ServerState.webDeathReason(context)
        if (death.isNotBlank()) {
            score -= 10; lines += "Web server died before: $death (-10)"
        }
        val restarts = ServerState.webRestartCount(context)
        if (restarts > 0) {
            val penalty = minOf(15, restarts * 3)
            score -= penalty
            lines += "Auto-restarts so far: $restarts (-$penalty)"
        }
        lines += "RAM ${device.ramAvailable} free of ${device.ramTotal}"
        lines += "Storage free: ${device.storageAvailable}"
        lines += "Android may still kill background work; " +
            "this score cannot promise uptime."
        return Report(score.coerceIn(0, 100), lines)
    }
}

object DiskRescue {
    data class Finding(val label: String, val bytes: Long, val path: String)

    /** Scan known reclaimable locations inside app storage. */
    fun scan(context: Context): List<Finding> {
        val root = RootfsManager.rootfsDir(context)
        val targets = listOf(
            "APT package cache" to "var/cache/apt/archives",
            "Ubuntu logs" to "var/log",
            "Temporary files" to "tmp",
            "Database backups" to "root/backups",
            "Service data volumes" to "root/data",
            "Websites" to "var/www",
        )
        return targets.map { (label, rel) ->
            val dir = File(root, rel)
            Finding(label, if (dir.exists()) dirSize(dir) else 0, "/$rel")
        }.sortedByDescending { it.bytes }
    }

    fun cleanCache(context: Context): String {
        val root = RootfsManager.rootfsDir(context)
        var freed = 0L
        listOf("var/cache/apt/archives", "tmp").forEach { rel ->
            val dir = File(root, rel)
            if (dir.exists()) {
                freed += dirSize(dir)
                dir.listFiles()?.forEach { it.deleteRecursively() }
            }
        }
        AuditLog.record(context, "disk rescue clean", "$freed bytes")
        return "Cleaned ${FileManager.humanSize(freed)} from package " +
            "cache and temporary files. Websites and backups untouched."
    }

    private fun dirSize(dir: File): Long =
        if (dir.isFile) dir.length()
        else dir.listFiles()?.sumOf { dirSize(it) } ?: 0
}

object Playbooks {
    data class Playbook(val name: String, val description: String, val command: String)

    val all = listOf(
        Playbook(
            "Health check",
            "Ubuntu version, disk, memory, listening ports.",
            "cat /etc/os-release | head -2; df -h /; free -h; " +
                "ss -tlnp 2>/dev/null | head -20 || netstat -tlnp 2>/dev/null | head -20",
        ),
        Playbook(
            "Update packages",
            "apt update and upgrade inside Ubuntu (can take minutes).",
            "apt-get update && DEBIAN_FRONTEND=noninteractive " +
                "apt-get upgrade -y",
        ),
        Playbook(
            "Clean disk",
            "Clear apt cache and old logs inside Ubuntu.",
            "apt-get clean; find /var/log -name '*.gz' -delete; " +
                "df -h /",
        ),
        Playbook(
            "Restart databases",
            "Restart MariaDB and PostgreSQL if installed.",
            "mysqladmin shutdown 2>/dev/null; " +
                "service postgresql restart 2>/dev/null; echo done",
        ),
    )
}

object PackageCatalog {
    data class Package(
        val name: String,
        val category: String,
        val description: String,
        val installCommand: String,
        val heavy: Boolean = false,
    )

    val all = listOf(
        Package("PHP", "Runtime", "PHP for websites and WordPress",
            AppManager.installCommand("PHP")),
        Package("Node.js", "Runtime", "Node.js and npm",
            AppManager.installCommand("Node.js")),
        Package("Python", "Runtime", "Python 3 and pip",
            AppManager.installCommand("Python")),
        Package("SQLite", "Database", "Light file database",
            DatabaseManager.installCommand("SQLite")),
        Package("MariaDB", "Database", "MySQL-compatible server",
            DatabaseManager.installCommand("MariaDB"), heavy = true),
        Package("PostgreSQL", "Database", "PostgreSQL server",
            DatabaseManager.installCommand("PostgreSQL"), heavy = true),
        Package("Redis", "Database", "In-memory cache (optional)",
            "apt-get update && DEBIAN_FRONTEND=noninteractive " +
                "apt-get install -y redis-server && echo Redis installed",
            heavy = true),
        Package("Git", "Tools", "Version control for project files",
            "apt-get update && DEBIAN_FRONTEND=noninteractive " +
                "apt-get install -y git && git --version"),
        Package("curl + wget", "Tools", "Download tools for terminal",
            "apt-get update && DEBIAN_FRONTEND=noninteractive " +
                "apt-get install -y curl wget ca-certificates"),
        Package("htop + nano", "Tools", "Process viewer and editor",
            "apt-get update && DEBIAN_FRONTEND=noninteractive " +
                "apt-get install -y htop nano"),
        Package("Nginx", "Web", "Reverse proxy (advanced)",
            "apt-get update && DEBIAN_FRONTEND=noninteractive " +
                "apt-get install -y nginx && nginx -v", heavy = true),
        Package("WordPress tools", "Web",
            "WP-CLI for guided WordPress management",
            "curl -O https://raw.githubusercontent.com/wp-cli/" +
                "builds/gh-pages/phar/wp-cli.phar && chmod +x wp-cli.phar " +
                "&& mv wp-cli.phar /usr/local/bin/wp && wp --version"),
    )
}

object EncryptedConfig {
    private const val ITERATIONS = 120_000

    /** AES-256-GCM + PBKDF2 export, password chosen by the user. */
    fun export(context: Context, password: String): String {
        require(password.length >= 8) { "Password must be at least 8 characters." }
        val plain = ProjectConfig.export(context).toByteArray(Charsets.UTF_8)
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE, key(password, salt),
            GCMParameterSpec(128, iv),
        )
        val encrypted = cipher.doFinal(plain)
        val root = JSONObject()
            .put("droidhostEncrypted", 1)
            .put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            .put("data", Base64.encodeToString(encrypted, Base64.NO_WRAP))
        AuditLog.record(context, "encrypted config exported")
        return root.toString(2)
    }

    fun import(context: Context, text: String, password: String): String {
        val root = runCatching { JSONObject(text) }.getOrNull()
            ?: return "That file is not DroidHost encrypted config."
        if (root.optInt("droidhostEncrypted") != 1) {
            return "That file is not DroidHost encrypted config."
        }
        return runCatching {
            val salt = Base64.decode(root.getString("salt"), Base64.NO_WRAP)
            val iv = Base64.decode(root.getString("iv"), Base64.NO_WRAP)
            val data = Base64.decode(root.getString("data"), Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE, key(password, salt),
                GCMParameterSpec(128, iv),
            )
            val plain = String(cipher.doFinal(data), Charsets.UTF_8)
            AuditLog.record(context, "encrypted config imported")
            ProjectConfig.import(context, plain)
        }.getOrElse { "Decrypt failed. Wrong password or damaged file." }
    }

    private fun key(password: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
    }
}

object DemoData {
    /** Fictional data for trying the map/canvas without a server. */
    val services = listOf(
        Triple("demo-blog", "PHP", "online"),
        Triple("demo-api", "Node.js", "online"),
        Triple("demo-shop", "WordPress", "paused"),
    )
    val databases = listOf(
        Triple("blog_db", "MariaDB", "3306"),
        Triple("api_db", "PostgreSQL", "5432"),
    )
}
