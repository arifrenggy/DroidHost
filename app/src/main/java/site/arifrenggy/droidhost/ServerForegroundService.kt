package site.arifrenggy.droidhost

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Foreground service that owns long-running Stage 0 work.
 *
 * Steps 0.6-0.8: while this service runs it health-checks the web
 * server every 45 seconds, records uptime/last check/restarts/death
 * reason, and auto-restarts a dead web server with the bounded
 * backoff policy from the Rust core. User intent ("desired") is kept
 * separate from observed state: a server the user stopped is never
 * revived, including after a phone restart. The web server is
 * local-network only; nothing here opens it to the internet.
 */
class ServerForegroundService : Service() {

    @Volatile
    private var webProcess: Process? = null

    private val webStarting = AtomicBoolean(false)
    private val restartScheduled = AtomicBoolean(false)
    private val restartAttempts = AtomicInteger(0)

    /** True only while handling an explicit user Stop. */
    @Volatile
    private var userStopping = false

    @Volatile
    private var lastHealthOk: Boolean? = null

    /** Consecutive failed health checks; death needs two in a row. */
    private val consecutiveHealthFailures = AtomicInteger(0)

    private var supervisor: ScheduledExecutorService? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                userStopping = true
                ServerState.setWebDesired(this, false)
                SupervisorLog.append(this, "User stopped DroidHost service and web server.")
                stopWebServer("Stopped by user.")
                ServerState.setRunning(this, false)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START_WEB -> {
                userStopping = false
                ServerState.setWebDesired(this, true)
                val recovery = intent.getBooleanExtra(EXTRA_RECOVERY, false)
                if (recovery) {
                    ServerState.setRecoveryResult(
                        this,
                        "Restoring web server after restart…",
                    )
                    SupervisorLog.append(
                        this,
                        "Recovery: web server was running before restart, restoring it.",
                    )
                }
                startForegroundWithNotification(web = true)
                ensureSupervisor()
                startWebServer(recovery = recovery)
                return START_STICKY
            }
            ACTION_STOP_WEB -> {
                userStopping = true
                ServerState.setWebDesired(this, false)
                SupervisorLog.append(this, "User stopped web server.")
                stopWebServer("Web server stopped by user.")
                startForegroundWithNotification(web = false)
                return START_STICKY
            }
            else -> {
                // Plain start, sticky restart after a system kill, or
                // app reopen: match reality. If the user wanted the
                // web server running, adopt it if it still answers or
                // bring it back; if they stopped it, leave it stopped.
                userStopping = false
                val desired = ServerState.isWebDesired(this)
                startForegroundWithNotification(
                    web = desired || webProcess?.isAlive == true,
                )
                ensureSupervisor()
                if (desired && RootfsManager.isInstalled(this)) {
                    SupervisorLog.append(
                        this,
                        "Service (re)started with web server desired; checking/adopting it.",
                    )
                    startWebServer(recovery = false)
                }
                return START_STICKY
            }
        }
    }

    override fun onDestroy() {
        supervisor?.shutdownNow()
        supervisor = null
        if (!userStopping) {
            // System kill / swipe: do not kill the web process here.
            // If it survives, the next start adopts it; if not, the
            // supervisor or boot recovery brings it back because the
            // user's desired state is still "running".
            SupervisorLog.append(
                this,
                "Service destroyed without user stop; web desired=" +
                    ServerState.isWebDesired(this) + ".",
            )
        }
        ServerState.setRunning(this, false)
        super.onDestroy()
    }

    // -- Supervisor ---------------------------------------------------

    private fun ensureSupervisor() {
        if (supervisor != null) return
        supervisor = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "droidhost-supervisor").apply { isDaemon = true }
        }.also { executor ->
            executor.scheduleWithFixedDelay(
                { runCatching { healthCheck() } },
                HEALTH_FIRST_DELAY_SECONDS,
                HEALTH_INTERVAL_SECONDS,
                TimeUnit.SECONDS,
            )
        }
    }

    private fun healthCheck() {
        // Scheduled jobs and per-service memory limits ride the
        // supervisor tick; both only run while this service lives.
        runCatching { CronJobs.runDue(this) }
        runCatching {
            AppManager.listApps(this).forEach { app ->
                if (app.memoryLimitMb > 0 &&
                    AppManager.isRunning(app.name)
                ) {
                    val rssMb = (AppManager.metrics(app.name)
                        ?.rssKb ?: 0) / 1024
                    if (rssMb > app.memoryLimitMb) {
                        SupervisorLog.append(
                            this,
                            "${app.name} used $rssMb MB over its " +
                                "${app.memoryLimitMb} MB limit; " +
                                "restarting.",
                        )
                        ActivityLog.record(
                            this,
                            "${app.name} restarted: memory limit " +
                                "${app.memoryLimitMb} MB exceeded " +
                                "($rssMb MB)",
                        )
                        AppManager.stopApp(app.name)
                        if (app.restartPolicy != "never") {
                            AppManager.startApp(this, app)
                        }
                    }
                }
            }
        }
        if (!ServerState.isWebDesired(this) || userStopping) return
        val port = WebServer.findRunningPort()
        val now = System.currentTimeMillis()
        ServerState.setWebLastCheck(this, now, port != null)
        if (port != null) {
            ServerState.setWebPort(this, port)
            ServerState.setWebRunning(this, true)
            if (ServerState.webStartedAt(this) == 0L) {
                ServerState.setWebStartedAt(this, now)
            }
            if (lastHealthOk == false) {
                SupervisorLog.append(
                    this,
                    "Health check OK again on port $port; incident over.",
                )
            }
            lastHealthOk = true
            consecutiveHealthFailures.set(0)
            restartAttempts.set(0)
            return
        }
        // One failed probe is not death: a busy phone or a browser
        // request in flight must not trigger a needless restart.
        // findRunningPort already retried; require two consecutive
        // failed checks (about 90 seconds) before declaring death.
        if (consecutiveHealthFailures.incrementAndGet() < 2 &&
            webProcess?.isAlive == true
        ) {
            SupervisorLog.append(
                this,
                "Health check failed once but web process is alive; " +
                    "waiting for the next check before acting.",
            )
            ServerState.setWebLastCheck(this, now, true)
            return
        }
        ServerState.setWebRunning(this, false)
        if (lastHealthOk != false) {
            val reason = "Health check: web server not answering on " +
                "ports ${WebServer.CANDIDATE_PORTS.joinToString()}."
            ServerState.setWebDeathReason(this, reason)
            SupervisorLog.append(this, "Web server died. $reason")
        }
        lastHealthOk = false
        scheduleRestart()
    }

    private fun scheduleRestart() {
        if (userStopping || !ServerState.isWebDesired(this)) return
        if (!restartScheduled.compareAndSet(false, true)) return
        val attempt = restartAttempts.incrementAndGet()
        val delay = NativeCore.restartDelaySeconds(attempt)
        if (delay == null) {
            restartScheduled.set(false)
            val reason = "Automatic restart gave up after " +
                "${attempt - 1} attempts. Last death: " +
                ServerState.webDeathReason(this)
            ServerState.setWebDeathReason(this, reason)
            ServerState.setWebLog(this, reason)
            SupervisorLog.append(this, reason)
            startForegroundWithNotification(web = false)
            return
        }
        SupervisorLog.append(
            this,
            "Scheduling automatic restart attempt $attempt in ${delay}s.",
        )
        val executor = supervisor
        if (executor == null) {
            restartScheduled.set(false)
            return
        }
        executor.schedule(
            {
                restartScheduled.set(false)
                runCatching {
                    if (userStopping || !ServerState.isWebDesired(this)) {
                        return@runCatching
                    }
                    if (WebServer.findRunningPort() != null) {
                        SupervisorLog.append(
                            this,
                            "Web server answering again; restart not needed.",
                        )
                        lastHealthOk = true
                        restartAttempts.set(0)
                        return@runCatching
                    }
                    val total = ServerState.incrementWebRestartCount(this)
                    SupervisorLog.append(
                        this,
                        "Automatic restart attempt $attempt (total restarts: $total).",
                    )
                    startWebServer(recovery = false)
                }
            },
            delay,
            TimeUnit.SECONDS,
        )
    }

    // -- Web server ---------------------------------------------------

    private fun startForegroundWithNotification(web: Boolean) {
        createNotificationChannel()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(web),
            type,
        )
        ServerState.setRunning(this, true)
    }

    private fun startWebServer(recovery: Boolean) {
        if (webProcess?.isAlive == true) {
            ServerState.setWebRunning(this, true)
            if (recovery) {
                ServerState.setRecoveryResult(
                    this,
                    "Recovered: web server already running on port " +
                        ServerState.webPort(this) + ".",
                )
            }
            return
        }
        if (!webStarting.compareAndSet(false, true)) return
        Thread {
            try {
                val ok = startWebServerChecked()
                if (recovery) {
                    val result = if (ok) {
                        "Recovered after restart: web server running on port " +
                            ServerState.webPort(this) + "."
                    } else {
                        "Recovery failed after restart: " +
                            ServerState.webLog(this).lineSequence()
                                .firstOrNull().orEmpty()
                    }
                    ServerState.setRecoveryResult(this, result)
                    SupervisorLog.append(this, result)
                }
            } finally {
                webStarting.set(false)
            }
        }.apply { isDaemon = true; start() }
    }

    /**
     * Probe before spawning: adopt a DroidHost server that is already
     * answering (earlier process still owns the port), skip ports used
     * by other apps with a plain-language note, use the first free one.
     * Returns true when a DroidHost server is running/adopted.
     */
    private fun startWebServerChecked(): Boolean {
        if (!RootfsManager.isInstalled(this)) {
            ServerState.setWebRunning(this, false)
            ServerState.setWebLog(this, "Ubuntu is not installed yet. Install it first.")
            SupervisorLog.append(this, "Web start skipped: Ubuntu not installed.")
            return false
        }
        val notes = mutableListOf<String>()
        var chosenPort: Int? = null
        for (port in WebServer.CANDIDATE_PORTS) {
            when (WebServer.probe(port).state) {
                WebServer.PortState.DROIDHOST -> {
                    ServerState.setWebPort(this, port)
                    ServerState.setWebRunning(this, true)
                    if (ServerState.webStartedAt(this) == 0L) {
                        ServerState.setWebStartedAt(
                            this,
                            System.currentTimeMillis(),
                        )
                    }
                    ServerState.setWebLog(
                        this,
                        "Web server was already running on port $port " +
                            "(earlier DroidHost process). Using it; " +
                            "Stop will shut it down.",
                    )
                    SupervisorLog.append(
                        this,
                        "Adopted already-running web server on port $port.",
                    )
                    lastHealthOk = true
                    startForegroundWithNotification(web = true)
                    return true
                }
                WebServer.PortState.OTHER -> {
                    notes += "Port $port is used by another app, " +
                        "so DroidHost will not take it."
                }
                WebServer.PortState.FREE -> {
                    chosenPort = port
                    break
                }
            }
        }
        val port = chosenPort
        if (port == null) {
            ServerState.setWebRunning(this, false)
            val message = (notes + "No free port found. Close the app using " +
                "these ports, then try again.").joinToString("\n")
            ServerState.setWebLog(this, message)
            SupervisorLog.append(this, "Web start failed: no free port.")
            return false
        }
        return try {
            val process = UbuntuRunner.processBuilder(
                this,
                WebServer.guestCommand(this, port),
            ).start()
            webProcess = process
            ServerState.setWebPort(this, port)
            ServerState.setWebRunning(this, true)
            ServerState.setWebStartedAt(this, System.currentTimeMillis())
            ServerState.setWebLog(
                this,
                (notes + "Starting Ubuntu web server on port $port…")
                    .joinToString("\n"),
            )
            SupervisorLog.append(this, "Started web server process on port $port.")
            startForegroundWithNotification(web = true)
            Thread {
                val log = StringBuilder(notes.joinToString("\n"))
                if (notes.isNotEmpty()) log.appendLine()
                runCatching {
                    process.inputStream.bufferedReader().forEachLine { line ->
                        synchronized(log) {
                            log.appendLine(line)
                            ServerState.setWebLog(this, log.toString())
                        }
                    }
                }
                val code = runCatching { process.waitFor() }.getOrNull()
                if (webProcess === process) {
                    webProcess = null
                    // Another DroidHost process may still be answering
                    // (adopted/duplicate); only claim stopped if not.
                    val stillUp = WebServer.answersAsDroidHost(port)
                    ServerState.setWebRunning(this, stillUp)
                    synchronized(log) {
                        log.appendLine(
                            if (stillUp) {
                                "This process ended (exit code: $code), but " +
                                    "the DroidHost page still answers on " +
                                    "port $port."
                            } else {
                                "Web server process ended (exit code: $code)."
                            }
                        )
                        ServerState.setWebLog(this, log.toString())
                    }
                    if (!stillUp && !userStopping &&
                        ServerState.isWebDesired(this)
                    ) {
                        val reason = "Web server process ended " +
                            "unexpectedly (exit code: $code)."
                        ServerState.setWebDeathReason(this, reason)
                        SupervisorLog.append(this, reason)
                        lastHealthOk = false
                        scheduleRestart()
                    }
                }
            }.apply { isDaemon = true; start() }
            true
        } catch (error: Exception) {
            webProcess = null
            ServerState.setWebRunning(this, false)
            val message = "Could not start web server: " +
                "${error.javaClass.simpleName}: ${error.message}"
            ServerState.setWebLog(this, message)
            SupervisorLog.append(this, message)
            false
        }
    }

    private fun stopWebServer(reason: String) {
        val process = webProcess
        webProcess = null
        restartAttempts.set(0)
        restartScheduled.set(false)
        lastHealthOk = null
        ServerState.setWebRunning(this, false)
        ServerState.setWebStartedAt(this, 0L)
        process?.destroy()
        // Also stop an adopted/leftover DroidHost web process we do
        // not hold a handle to. Only our own script is matched.
        Thread {
            runCatching {
                if (process != null &&
                    !process.waitFor(5, TimeUnit.SECONDS)
                ) {
                    process.destroyForcibly()
                }
            }
            val killed = WebServer.killOwnedWebProcesses()
            if (killed > 0) {
                ServerState.setWebLog(
                    this,
                    "$reason Stopped $killed DroidHost web process(es).",
                )
                SupervisorLog.append(
                    this,
                    "$reason Stopped $killed DroidHost web process(es).",
                )
            }
        }.apply { isDaemon = true; start() }
        ServerState.setWebLog(this, reason)
    }

    private fun buildNotification(web: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ServerForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val restarts = ServerState.webRestartCount(this)
        val title = if (web) {
            "DroidHost web server running"
        } else {
            "DroidHost test service running"
        }
        val text = if (web) {
            "Ubuntu page on port ${ServerState.webPort(this)}, local network " +
                "only. Checked every 45 seconds" +
                if (restarts > 0) "; auto-restarts so far: $restarts." else "."
        } else {
            "Stage 0 test service. No web server is open."
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "DroidHost server",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Shows while the user-started DroidHost server is running."
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val ACTION_START = "site.arifrenggy.droidhost.action.START"
        const val ACTION_STOP = "site.arifrenggy.droidhost.action.STOP"
        const val ACTION_START_WEB = "site.arifrenggy.droidhost.action.START_WEB"
        const val ACTION_STOP_WEB = "site.arifrenggy.droidhost.action.STOP_WEB"
        private const val EXTRA_RECOVERY = "recovery"
        private const val CHANNEL_ID = "droidhost_server"
        private const val NOTIFICATION_ID = 1001
        private const val HEALTH_FIRST_DELAY_SECONDS = 20L
        private const val HEALTH_INTERVAL_SECONDS = 45L

        fun start(context: Context) = send(context, ACTION_START)
        fun stop(context: Context) {
            val intent = Intent(context, ServerForegroundService::class.java)
                .setAction(ACTION_STOP)
            context.startService(intent)
        }

        fun startWeb(context: Context) = send(context, ACTION_START_WEB)
        fun stopWeb(context: Context) = send(context, ACTION_STOP_WEB)

        /** Boot/package-replaced recovery of a previously running server. */
        fun startWebRecovery(context: Context) {
            val intent = Intent(context, ServerForegroundService::class.java)
                .setAction(ACTION_START_WEB)
                .putExtra(EXTRA_RECOVERY, true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        private fun send(context: Context, action: String) {
            val intent = Intent(context, ServerForegroundService::class.java)
                .setAction(action)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
