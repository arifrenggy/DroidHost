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

/**
 * Foreground service that owns long-running Stage 0 work.
 *
 * It keeps the notification + Stop action, and (step 0.5) owns the
 * Ubuntu web-server process so Android sees one user-started service
 * instead of a loose child process. The web server is local-network
 * only; nothing here opens it to the internet.
 */
class ServerForegroundService : Service() {

    @Volatile
    private var webProcess: Process? = null

    @Volatile
    private var webLogThread: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopWebServer("Stopped by user.")
                ServerState.setRunning(this, false)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START_WEB -> {
                startForegroundWithNotification(web = true)
                startWebServer()
                return START_STICKY
            }
            ACTION_STOP_WEB -> {
                stopWebServer("Web server stopped by user.")
                startForegroundWithNotification(web = false)
                return START_STICKY
            }
            else -> {
                startForegroundWithNotification(web = webProcess?.isAlive == true)
                return START_STICKY
            }
        }
    }

    override fun onDestroy() {
        stopWebServer("Service destroyed.")
        ServerState.setRunning(this, false)
        super.onDestroy()
    }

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

    private fun startWebServer() {
        if (webProcess?.isAlive == true) {
            ServerState.setWebRunning(this, true)
            return
        }
        if (!RootfsManager.isInstalled(this)) {
            ServerState.setWebRunning(this, false)
            ServerState.setWebLog(this, "Ubuntu is not installed yet. Install it first.")
            return
        }
        try {
            val process = UbuntuRunner.processBuilder(this, WebServer.guestCommand(this))
                .start()
            webProcess = process
            ServerState.setWebRunning(this, true)
            ServerState.setWebLog(this, "Starting Ubuntu web server on port ${WebServer.PORT}…")
            webLogThread = Thread {
                val log = StringBuilder()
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
                    ServerState.setWebRunning(this, false)
                    synchronized(log) {
                        log.appendLine("Web server process ended (exit code: $code).")
                        ServerState.setWebLog(this, log.toString())
                    }
                }
            }.apply { isDaemon = true; start() }
        } catch (error: Exception) {
            webProcess = null
            ServerState.setWebRunning(this, false)
            ServerState.setWebLog(
                this,
                "Could not start web server: ${error.javaClass.simpleName}: ${error.message}",
            )
        }
    }

    private fun stopWebServer(reason: String) {
        val process = webProcess
        webProcess = null
        ServerState.setWebRunning(this, false)
        if (process != null) {
            process.destroy()
            Thread {
                runCatching {
                    if (!process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) {
                        process.destroyForcibly()
                    }
                }
            }.apply { isDaemon = true; start() }
            ServerState.setWebLog(this, reason)
        }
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
        val title = if (web) {
            "DroidHost web server running"
        } else {
            "DroidHost test service running"
        }
        val text = if (web) {
            "Ubuntu page on port ${WebServer.PORT}, local network only."
        } else {
            "Stage 0 test service. No web server is open."
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle(title)
            .setContentText(text)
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
        private const val CHANNEL_ID = "droidhost_server"
        private const val NOTIFICATION_ID = 1001

        fun start(context: Context) = send(context, ACTION_START)
        fun stop(context: Context) {
            val intent = Intent(context, ServerForegroundService::class.java)
                .setAction(ACTION_STOP)
            context.startService(intent)
        }

        fun startWeb(context: Context) = send(context, ACTION_START_WEB)
        fun stopWeb(context: Context) = send(context, ACTION_STOP_WEB)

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
