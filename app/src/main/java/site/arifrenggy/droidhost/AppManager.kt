package site.arifrenggy.droidhost

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * User apps: PHP, WordPress, Node.js, Python, or a manual HTTP
 * process. Each has its own folder, port, environment, log, and
 * start/stop. Runtimes install on demand inside Ubuntu via apt;
 * nothing downloads until the user taps install.
 */
object AppManager {

    data class AppEntry(
        val name: String,
        val type: String,
        val port: Int,
        val command: String,
        val env: String,
    )

    private const val PREFS = "droidhost_apps"
    private const val KEY_APPS = "apps_json"
    val TYPES = listOf("PHP", "WordPress", "Node.js", "Python", "Manual")

    private val processes = mutableMapOf<String, Process>()
    private val logs = mutableMapOf<String, StringBuilder>()

    fun listApps(context: Context): List<AppEntry> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_APPS, "[]") ?: "[]"
        val array = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        return (0 until array.length()).mapNotNull { i ->
            val obj = array.optJSONObject(i) ?: return@mapNotNull null
            AppEntry(
                obj.optString("name"),
                obj.optString("type"),
                obj.optInt("port"),
                obj.optString("command"),
                obj.optString("env"),
            )
        }.filter { it.name.isNotBlank() }
    }

    private fun saveApps(context: Context, apps: List<AppEntry>) {
        val array = JSONArray()
        apps.forEach { app ->
            array.put(
                JSONObject()
                    .put("name", app.name)
                    .put("type", app.type)
                    .put("port", app.port)
                    .put("command", app.command)
                    .put("env", app.env)
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_APPS, array.toString()).apply()
    }

    fun guestDir(app: AppEntry): String = when (app.type) {
        "Manual" -> "/root/apps/${app.name}"
        else -> "/var/www/${app.name}"
    }

    fun createApp(
        context: Context,
        name: String,
        type: String,
        port: Int,
        command: String,
        env: String,
    ): String? {
        if (!SiteManager.isValidName(name)) {
            return "Use lowercase letters, numbers, and dashes only."
        }
        if (port !in 1024..65535) return "Port must be between 1024 and 65535."
        val apps = listApps(context)
        if (apps.any { it.name == name }) return "An app named \"$name\" exists."
        if (apps.any { it.port == port }) {
            return "Port $port is already used by another DroidHost app."
        }
        val finalCommand = command.ifBlank { defaultCommand(type, name, port) }
        if (finalCommand.isBlank()) return "Enter the start command."
        val app = AppEntry(name, type, port, finalCommand, env)
        val dir = FileManager.resolve(context, guestDir(app))
            ?: return "App folder path is not allowed."
        dir.mkdirs()
        writeTemplate(dir, app)
        saveApps(context, apps + app)
        return null
    }

    fun deleteApp(context: Context, name: String) {
        stopApp(name)
        saveApps(context, listApps(context).filter { it.name != name })
    }

    fun isRunning(name: String): Boolean = processes[name]?.isAlive == true

    fun log(name: String): String =
        synchronized(logs) { logs[name]?.toString() ?: "" }

    fun startApp(context: Context, app: AppEntry): String {
        if (isRunning(app.name)) return "\"${app.name}\" is already running."
        if (!RootfsManager.isInstalled(context)) return "Install Ubuntu first."
        val envExports = app.env.lineSequence()
            .map { it.trim() }
            .filter { it.contains('=') }
            .joinToString("\n") { line ->
                val key = line.substringBefore('=').trim()
                val value = line.substringAfter('=')
                "export $key='${value.replace("'", "'\\''")}'"
            }
        val script = "cd ${guestDir(app)} && export PORT=${app.port}\n" +
            envExports + "\nexec " + app.command
        return try {
            val process = UbuntuRunner.processBuilder(
                context, listOf("/bin/sh", "-c", script),
            ).start()
            processes[app.name] = process
            val buffer = StringBuilder()
            synchronized(logs) { logs[app.name] = buffer }
            Thread {
                runCatching {
                    process.inputStream.bufferedReader().forEachLine { line ->
                        synchronized(buffer) {
                            buffer.appendLine(line)
                            if (buffer.length > 8_000) {
                                buffer.delete(0, buffer.length - 8_000)
                            }
                        }
                    }
                }
                val code = runCatching { process.waitFor() }.getOrNull()
                synchronized(buffer) {
                    buffer.appendLine("(process ended, exit code: $code)")
                }
            }.apply { isDaemon = true; start() }
            "Started \"${app.name}\" on port ${app.port} (local network only)."
        } catch (error: Exception) {
            "Could not start: ${error.javaClass.simpleName}: ${error.message}"
        }
    }

    fun stopApp(name: String): String {
        val process = processes.remove(name)
        process?.destroyForcibly()
        return if (process != null) {
            "Stopped \"$name\"."
        } else {
            "\"$name\" was not running."
        }
    }

    /** apt install command for a runtime, run only on user tap. */
    fun installCommand(runtime: String): String = when (runtime) {
        "PHP" -> "apt-get update && DEBIAN_FRONTEND=noninteractive " +
            "apt-get install -y php-cli php-mysql php-sqlite3"
        "Node.js" -> "apt-get update && DEBIAN_FRONTEND=noninteractive " +
            "apt-get install -y nodejs npm"
        "Python" -> "apt-get update && DEBIAN_FRONTEND=noninteractive " +
            "apt-get install -y python3"
        else -> ""
    }

    fun defaultCommand(type: String, name: String, port: Int): String =
        when (type) {
            "PHP", "WordPress" -> "php -S 0.0.0.0:$port -t /var/www/$name"
            "Node.js" -> "node server.js"
            "Python" -> "python3 app.py"
            else -> ""
        }

    private fun writeTemplate(dir: File, app: AppEntry) {
        when (app.type) {
            "PHP" -> File(dir, "index.php").writeText(
                "<?php echo '<h1>${app.name}</h1><p>PHP ' . PHP_VERSION . " +
                    "' served by DroidHost.</p>';\n"
            )
            "WordPress" -> File(dir, "README-droidhost.txt").writeText(
                "Install WordPress here from the terminal:\n" +
                    "cd /var/www/${app.name}\n" +
                    "apt-get install -y curl && curl -O https://wordpress.org/latest.tar.gz\n" +
                    "tar xzf latest.tar.gz --strip-components=1\n" +
                    "Then create a MariaDB database on the Databases page " +
                    "and open this app's address to run the WordPress setup.\n"
            )
            "Node.js" -> File(dir, "server.js").writeText(
                "const http = require('http');\n" +
                    "const port = process.env.PORT || ${app.port};\n" +
                    "http.createServer((req, res) => {\n" +
                    "  res.writeHead(200, {'Content-Type': 'text/html'});\n" +
                    "  res.end('<h1>${app.name}</h1><p>Node.js served by DroidHost.</p>');\n" +
                    "}).listen(port, '0.0.0.0');\n" +
                    "console.log('listening on ' + port);\n"
            )
            "Python" -> File(dir, "app.py").writeText(
                "import os\nfrom http.server import BaseHTTPRequestHandler, HTTPServer\n\n" +
                    "class Handler(BaseHTTPRequestHandler):\n" +
                    "    def do_GET(self):\n" +
                    "        body = b'<h1>${app.name}</h1><p>Python served by DroidHost.</p>'\n" +
                    "        self.send_response(200)\n" +
                    "        self.send_header('Content-Type', 'text/html')\n" +
                    "        self.send_header('Content-Length', str(len(body)))\n" +
                    "        self.end_headers()\n" +
                    "        self.wfile.write(body)\n\n" +
                    "port = int(os.environ.get('PORT', '${app.port}'))\n" +
                    "print('listening on', port, flush=True)\n" +
                    "HTTPServer(('0.0.0.0', port), Handler).serve_forever()\n"
            )
        }
    }
}
