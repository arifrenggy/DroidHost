package site.arifrenggy.droidhost

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

/**
 * Stage 0 test screen.
 *
 * Shows device facts, the Rust core health check, the PRoot probe result,
 * and foreground-service start/stop. No web server is opened in this build.
 * Server logic stays out of the UI: Kotlin handles Android lifecycle and
 * permissions, the Rust core will own supervision.
 */
class MainActivity : ComponentActivity() {

    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var statusView: TextView
    private lateinit var logView: TextView
    private lateinit var autostartCheck: CheckBox

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }

        root.addView(title("DroidHost — Stage 0 test"))
        root.addView(body(
            "This build only proves the app shell: device info, Rust core, " +
                "foreground service, and the PRoot probe. No website is served yet " +
                "and nothing is opened to the internet."
        ))

        statusView = body("")
        root.addView(statusView)

        root.addView(button("Refresh device info") { refreshStatus() })
        root.addView(button("Run PRoot probe") { runProotProbe() })
        root.addView(button("Start test service") {
            requestNotificationPermissionIfNeeded()
            ServerForegroundService.start(this)
            appendLog("Start requested. Check the notification shade for the Stop action.")
            refreshStatus()
        })
        root.addView(button("Stop test service") {
            ServerForegroundService.stop(this)
            appendLog("Stop requested.")
            refreshStatus()
        })

        autostartCheck = CheckBox(this).apply {
            text = "Start test service after phone restart"
            isChecked = ServerState.isAutostartEnabled(this@MainActivity)
            setOnCheckedChangeListener { _, checked ->
                ServerState.setAutostartEnabled(this@MainActivity, checked)
                appendLog("Autostart after restart: $checked")
            }
        }
        root.addView(autostartCheck)

        root.addView(button("Open battery optimization settings") {
            // Let the user decide; DroidHost must not silently exempt itself.
            val intent = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:$packageName"),
            )
            runCatching { startActivity(intent) }
                .onFailure {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
        })

        root.addView(title("Log"))
        logView = body("Ready.")
        root.addView(logView)

        setContentView(ScrollView(this).apply { addView(root) })
        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        if (::statusView.isInitialized) refreshStatus()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun refreshStatus() {
        statusView.text = buildString {
            appendLine("Device")
            appendLine(DeviceInfo.collect(this@MainActivity))
            appendLine()
            appendLine("Rust core loaded: ${NativeCore.isLoaded()}")
            appendLine("Rust core version: ${NativeCore.version()}")
            appendLine("Rust core health: ${NativeCore.healthCheck()}")
            appendLine()
            appendLine("Test service running (last known): ${ServerState.isRunning(this@MainActivity)}")
            append("Autostart after restart: ${ServerState.isAutostartEnabled(this@MainActivity)}")
        }
    }

    private fun runProotProbe() {
        appendLog("Running PRoot probe...")
        executor.execute {
            val result = ProotProbe.run(applicationContext)
            runOnUiThread { appendLog(result.render()) }
        }
    }

    private fun appendLog(message: String) {
        logView.text = message
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_NOTIFICATIONS,
            )
        }
    }

    private fun title(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 20f
        setPadding(0, dp(16), 0, dp(8))
    }

    private fun body(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 15f
        setPadding(0, dp(4), 0, dp(8))
        setTextIsSelectable(true)
    }

    private fun button(text: String, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        setOnClickListener { onClick() }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val REQUEST_NOTIFICATIONS = 1001
    }
}
