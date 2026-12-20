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
        val database: String = "",
        val domain: String = "",
        val autoStart: Boolean = false,
        val source: String = "template",
        val environment: String = "production",
        val healthcheckPath: String = "/",
        val restartPolicy: String = "on-failure",
        val memoryLimitMb: Int = 0,
    )

    private const val PREFS = "droidhost_apps"
    private const val KEY_APPS = "apps_json"
    val TYPES = listOf("Static", "PHP", "WordPress", "Node.js", "Python", "Manual")

    private val processes = mutableMapOf<String, Process>()
    private val paused = mutableSetOf<String>()
    private val startedAt = mutableMapOf<String, Long>()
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
                obj.optString("database"),
                obj.optString("domain"),
                obj.optBoolean("autoStart"),
                obj.optString("source", "template"),
                obj.optString("environment", "production"),
                obj.optString("healthcheckPath", "/"),
                obj.optString("restartPolicy", "on-failure"),
                obj.optInt("memoryLimitMb"),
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
                    .put("database", app.database)
                    .put("domain", app.domain)
                    .put("autoStart", app.autoStart)
                    .put("source", app.source)
                    .put("environment", app.environment)
                    .put("healthcheckPath", app.healthcheckPath)
                    .put("restartPolicy", app.restartPolicy)
                    .put("memoryLimitMb", app.memoryLimitMb)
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
        database: String = "",
        domain: String = "",
        autoStart: Boolean = false,
        source: String = "template",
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
        val app = AppEntry(name, type, port, finalCommand, env, database, domain, autoStart, source)
        val dir = FileManager.resolve(context, guestDir(app))
            ?: return "App folder path is not allowed."
        dir.mkdirs()
        if (source == "template" || source == "empty") writeTemplate(dir, app)
        if (type == "Static") writeStaticServer(dir, app)
        saveApps(context, apps + app)
        return null
    }

    fun deleteApp(context: Context, name: String) {
        stopApp(name)
        saveApps(context, listApps(context).filter { it.name != name })
    }

    fun isRunning(name: String): Boolean = processes[name]?.isAlive == true

    fun isPaused(name: String): Boolean = name in paused && isRunning(name)

    /**
     * Real pause: SIGSTOP the whole host process tree (PRoot + guest
     * children). Resume sends SIGCONT. The listening socket stays
     * open but the process does no work until resumed.
     */
    fun pauseApp(name: String): String {
        val process = processes[name]
            ?: return "\"$name\" is not running."
        if (!process.isAlive) return "\"$name\" is not running."
        if (name in paused) return "\"$name\" is already paused."
        val ok = ProcessTree.signalTree(process, ProcessTree.SIGSTOP)
        if (ok) paused.add(name)
        return if (ok) {
            "Paused \"$name\". It keeps its port but does no work " +
                "until you resume it."
        } else {
            "Could not pause \"$name\" on this phone."
        }
    }

    fun resumeApp(name: String): String {
        val process = processes[name]
            ?: return "\"$name\" is not running."
        if (name !in paused) return "\"$name\" is not paused."
        val ok = ProcessTree.signalTree(process, ProcessTree.SIGCONT)
        if (ok) paused.remove(name)
        return if (ok) "Resumed \"$name\"." else "Could not resume \"$name\"."
    }

    /** Uptime of a running project in ms, or null when stopped. */
    fun uptimeMillis(name: String): Long? {
        if (!isRunning(name)) return null
        val started = startedAt[name] ?: return null
        return System.currentTimeMillis() - started
    }

    /** Real RAM/CPU metrics for a running project, or null. */
    fun metrics(name: String): ProcessTree.Metrics? {
        val process = processes[name] ?: return null
        if (!process.isAlive) return null
        return ProcessTree.metrics(process)
    }

    /** Save edited project settings (variables, domain, port...). */
    fun updateApp(context: Context, updated: AppEntry): String? {
        if (updated.port !in 1024..65535) {
            return "Port must be between 1024 and 65535."
        }
        val apps = listApps(context)
        if (apps.any { it.name != updated.name && it.port == updated.port }) {
            return "Port ${updated.port} is already used by another project."
        }
        saveApps(
            context,
            apps.map { if (it.name == updated.name) updated else it },
        )
        return null
    }

    /** Suggested free project port, starting at 8081. */
    fun suggestPort(context: Context): Int {
        val used = listApps(context).map { it.port }.toSet()
        var port = 8081
        while (port in used) port++
        return port
    }

    /** Static sites created before projects existed, as projects. */
    fun legacyStaticProjects(context: Context): List<AppEntry> {
        val known = listApps(context).map { it.name }.toSet()
        return SiteManager.listSites(context)
            .filter { it !in known }
            .map { name ->
                AppEntry(
                    name, "Static", 8080,
                    "perl .droidhost-static.pl 8080", "",
                    source = "existing site",
                )
            }
    }

    fun log(name: String): String =
        synchronized(logs) { logs[name]?.toString() ?: "" }

    fun startApp(context: Context, app: AppEntry): String {
        if (isRunning(app.name)) return "\"${app.name}\" is already running."
        if (!RootfsManager.isInstalled(context)) return "Install Ubuntu first."
        val envExports = (SharedVariables.get(context) + "\n" +
            resolveReferences(context, app)).lineSequence()
            .map { it.trim() }
            .filter { it.contains('=') }
            .joinToString("\n") { line ->
                val key = line.substringBefore('=').trim()
                val value = line.substringAfter('=')
                "export $key='${value.replace("'", "'\\''")}'"
            }
        val dbEnv = buildString {
            append("\nexport DROIDHOST_PROJECT_NAME='droidhost'")
            append("\nexport DROIDHOST_SERVICE_NAME='${app.name}'")
            append("\nexport DROIDHOST_ENVIRONMENT='${app.environment}'")
            append("\nexport DROIDHOST_PUBLIC_DOMAIN='${app.domain.ifBlank { "127.0.0.1" }}'")
            append("\nexport DROIDHOST_VOLUME_PATH='/root/data/${app.name}'")
            if (app.database.isNotBlank()) {
                append("\nexport DROIDHOST_DATABASE='${app.database}'")
                linkedDatabase(context, app)?.let { db ->
                    append("\nexport DATABASE_URL='${databaseUrl(db)}'")
                }
            }
        }
        FileManager.resolve(context, "/root/data/${app.name}")?.mkdirs()
        val script = "mkdir -p /root/data/${app.name} && " +
            "cd ${guestDir(app)} && export PORT=${app.port}\n" +
            envExports + dbEnv + "\nexec " + app.command
        return try {
            val process = UbuntuRunner.processBuilder(
                context, listOf("/bin/sh", "-c", script),
            ).start()
            processes[app.name] = process
            startedAt[app.name] = System.currentTimeMillis()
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
        paused.remove(name)
        startedAt.remove(name)
        val process = processes.remove(name)
        // A paused (SIGSTOP) tree must be continued before it can die.
        if (process != null) {
            ProcessTree.signalTree(process, ProcessTree.SIGCONT)
        }
        process?.destroyForcibly()
        return if (process != null) {
            "Stopped \"$name\"."
        } else {
            "\"$name\" was not running."
        }
    }

    fun linkedDatabase(context: Context, app: AppEntry): DatabaseManager.DbEntry? {
        val name = app.database.substringAfter(": ", app.database).trim()
        return DatabaseManager.list(context).firstOrNull { it.name == name }
    }

    /** Connection URL; passwords are never stored, so server DBs omit it. */
    fun databaseUrl(db: DatabaseManager.DbEntry): String = when (db.type) {
        "SQLite" -> "sqlite:///root/databases/${db.name}.db"
        "MariaDB" -> "mysql://${db.user}@127.0.0.1:${db.port}/${db.name}"
        else -> "postgresql://${db.user}@127.0.0.1:${db.port}/${db.name}"
    }

    /**
     * Railway-style variable references: a value may contain
     * ${{DatabaseName.DATABASE_URL}} (also .HOST/.PORT/.USER/.NAME),
     * resolved from the database registry at start time.
     */
    fun resolveReferences(context: Context, app: AppEntry): String {
        val pattern = Regex("""\$\{\{\s*([A-Za-z0-9_-]+)\.([A-Z_]+)\s*}}""")
        return pattern.replace(app.env) { match ->
            val db = DatabaseManager.list(context)
                .firstOrNull { it.name == match.groupValues[1] }
                ?: return@replace match.value
            when (match.groupValues[2]) {
                "DATABASE_URL" -> databaseUrl(db)
                "HOST" -> "127.0.0.1"
                "PORT" -> db.port.toString()
                "USER" -> db.user
                "NAME" -> db.name
                else -> match.value
            }
        }
    }

    /** Persistent volume folder size in bytes, or null if absent. */
    fun volumeBytes(context: Context, app: AppEntry): Long? {
        val dir = FileManager.resolve(context, "/root/data/${app.name}")
            ?: return null
        if (!dir.exists()) return null
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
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
            "Static" -> "perl .droidhost-static.pl $port"
            "PHP", "WordPress" -> "php -S 0.0.0.0:$port -t /var/www/$name"
            "Node.js" -> "node server.js"
            "Python" -> "python3 app.py"
            else -> ""
        }

    /**
     * Tiny static file server in Perl (already in Ubuntu Base, no
     * install needed). Serves the project folder on its own port.
     */
    fun writeStaticServer(dir: File, app: AppEntry) {
        File(dir, ".droidhost-static.pl").writeText(STATIC_SERVER)
        if (!File(dir, "index.html").exists() && app.source != "upload") {
            File(dir, "index.html").writeText(
                "<!doctype html><html><head><meta charset=\"utf-8\">" +
                    "<meta name=\"viewport\" content=\"width=device-width," +
                    " initial-scale=1\"><title>${app.name}</title></head>" +
                    "<body style=\"font-family:sans-serif;margin:2rem\">" +
                    "<h1>${app.name}</h1><p>Static website served by " +
                    "DroidHost from an Android phone.</p></body></html>\n"
            )
        }
    }

    private const val STATIC_SERVER = """
use strict; use warnings;
use IO::Socket::INET;
my ${'$'}port = ${'$'}ARGV[0] || 8080;
my %mime = (html=>'text/html', htm=>'text/html', css=>'text/css',
  js=>'text/javascript', json=>'application/json', png=>'image/png',
  jpg=>'image/jpeg', jpeg=>'image/jpeg', gif=>'image/gif',
  svg=>'image/svg+xml', ico=>'image/x-icon', txt=>'text/plain',
  webp=>'image/webp', woff2=>'font/woff2');
my ${'$'}server = IO::Socket::INET->new(LocalPort=>${'$'}port, Listen=>16,
  ReuseAddr=>1, Proto=>'tcp') or die "cannot listen on ${'$'}port: ${'$'}!";
print "static server listening on ${'$'}port\n";
${'$'}| = 1;
while (my ${'$'}c = ${'$'}server->accept) {
  my ${'$'}pid = fork();
  if (defined ${'$'}pid && ${'$'}pid == 0) {
    close ${'$'}server;
    my ${'$'}req = <${'$'}c>;
    if (defined ${'$'}req && ${'$'}req =~ m{^GET ([^ ?]+)}) {
      my ${'$'}path = ${'$'}1;
      ${'$'}path =~ s/%([0-9a-fA-F]{2})/chr hex ${'$'}1/ge;
      ${'$'}path = '/index.html' if ${'$'}path eq '/';
      ${'$'}path .= 'index.html' if ${'$'}path =~ m{/${'$'}};
      if (${'$'}path =~ /\.\./) { print ${'$'}c "HTTP/1.1 403 Forbidden\r\n\r\n"; }
      elsif (open my ${'$'}fh, '<', '.' . ${'$'}path) {
        binmode ${'$'}fh;
        my (${'$'}ext) = ${'$'}path =~ /\.([a-zA-Z0-9]+)${'$'}/;
        my ${'$'}type = ${'$'}mime{lc(${ '$'}ext // '')} || 'application/octet-stream';
        my ${'$'}size = -s ${'$'}fh;
        print ${'$'}c "HTTP/1.1 200 OK\r\nContent-Type: ${'$'}type\r\n" .
          "Content-Length: ${'$'}size\r\nX-DroidHost: static\r\n" .
          "Connection: close\r\n\r\n";
        my ${'$'}buf; while (read(${ '$'}fh, ${'$'}buf, 8192)) { print ${'$'}c ${'$'}buf; }
        close ${'$'}fh;
      } else {
        print ${'$'}c "HTTP/1.1 404 Not Found\r\nContent-Type: text/plain\r\n" .
          "Connection: close\r\n\r\nNot found\n";
      }
    }
    close ${'$'}c;
    exit 0;
  }
  close ${'$'}c;
}
"""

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
