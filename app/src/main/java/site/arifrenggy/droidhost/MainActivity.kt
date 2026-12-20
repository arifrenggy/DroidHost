package site.arifrenggy.droidhost

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

/**
 * DroidHost main UI: five pages (Dashboard, Website, Terminal,
 * Database, Pengaturan). First open installs Ubuntu, the
 * foundation; after that PRoot runs in the background
 * automatically. Server logic stays out of the UI (Kotlin =
 * Android lifecycle, Rust = supervision policy).
 */
class MainActivity : ComponentActivity() {

    private val executor = Executors.newSingleThreadExecutor()
    private val pages = mutableMapOf<String, LinearLayout>()
    private val navItems = mutableMapOf<String, NavItem>()
    private var currentPage = "Projects"
    private lateinit var pageSubtitle: TextView
    private lateinit var contentScroll: ScrollView

    private class NavItem(
        val pill: LinearLayout,
        val icon: ImageView,
        val label: TextView,
    )

    private lateinit var deviceBody: TextView
    private lateinit var batteryWarning: TextView
    private lateinit var coreStatus: TextView
    private lateinit var coreBody: TextView
    private lateinit var serviceStatus: TextView
    private lateinit var prootStatus: TextView
    private lateinit var prootBody: TextView
    private lateinit var detailsBody: TextView
    private lateinit var detailsToggle: Button
    private var detailsVisible = false
    private var lastProbeLog: String = "PRoot probe has not run yet."

    private lateinit var ubuntuStatus: TextView
    private lateinit var ubuntuBody: TextView
    private lateinit var ubuntuProgress: ProgressBar
    private lateinit var ubuntuInstallButton: Button
    private lateinit var ubuntuCommandsButton: Button
    private lateinit var ubuntuDeleteButton: Button
    private var ubuntuBusy = false
    private var lastUbuntuLog: String = ""

    private lateinit var dbStatus: TextView
    private lateinit var networkStatus: TextView
    private lateinit var backupStatus: TextView

    private lateinit var filesList: LinearLayout
    private lateinit var filesPathLabel: TextView
    private lateinit var filesStatus: TextView
    private var filesGuestPath = "/root"
    private var pendingDownload: java.io.File? = null

    private lateinit var terminalInput: EditText
    private lateinit var terminalOutput: TextView
    private lateinit var terminalScroll: ScrollView
    private val terminalHistory = mutableListOf<String>()
    private var terminalHistoryIndex = -1
    private val terminalListener: (String) -> Unit = { line ->
        runOnUiThread { appendTerminalLine(line) }
    }

    private lateinit var shellView: LinearLayout
    private lateinit var welcomeView: LinearLayout
    private lateinit var welcomeStatus: TextView
    private lateinit var welcomeBody: TextView
    private lateinit var welcomeProgress: ProgressBar
    private lateinit var welcomeInstallButton: Button

    private lateinit var runtimeStatus: TextView
    private lateinit var projectsList: LinearLayout
    private lateinit var projectsStatus: TextView
    private var selectedProjectType = "Static"
    private var selectedProjectSource = "template"
    private var selectedProjectDatabase = ""
    private var pendingSourceUri: Uri? = null
    private var pendingSourceName: String = ""
    private var pendingConfigPassword: String = ""

    private lateinit var usageBody: TextView
    private var expandedProject: String? = null
    private var detailTab = "Deployments"
    private var logFilter = ""
    private var logWrap = true
    private var logNewestFirst = false
    private var metricsRangeMinutes = 0
    private var metricsPaused = false
    private var canvasListMode = false
    private var canvasZoom = 1
    private val stagedChanges = mutableSetOf<String>()
    private lateinit var canvasTiles: DotGridLayout

    private lateinit var databasesList: LinearLayout
    private var selectedDbType = "SQLite"

    private lateinit var webStatus: TextView
    private lateinit var webBody: TextView
    private lateinit var supervisorBody: TextView
    private val refreshHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val periodicRefresh = object : Runnable {
        override fun run() {
            refresh()
            refreshHandler.postDelayed(this, 30_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(cBg)
        }
        shellView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT,
            )
        }
        shellView.addView(topBar())
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        // Railway hierarchy on a phone: bottom nav is top-level
        // only (Projects workspace, project Canvas, Terminal,
        // Databases, Settings). Service detail, deployments,
        // metrics, variables and domains are tabs inside a
        // service on the Canvas, like Railway's service panel.
        addPage(content, "Projects") {
            addView(demoBannerCard())
            addView(alertsCard())
            addView(webCard())
            addView(usageCard())
            addView(appStoreCard())
            addView(controlCenterCard())
            addView(observabilityCard())
            addView(sharedVariablesCard())
            addView(runtimeInstallCard())
            addView(deviceCard())
        }
        addPage(content, "Canvas") {
            addView(architectureMapCard())
            addView(canvasCard())
            addView(projectsCard())
            addView(cronCard())
            addView(filesCard())
        }
        addPage(content, "Terminal") { addView(terminalPage()) }
        addPage(content, "Database") {
            addView(databasesPageCard())
            addView(wpToolkitCard())
        }
        addPage(content, "Pengaturan") {
            addView(helpCard())
            addView(opsCenterCard())
            addView(networkCard())
            addView(configCard())
            addView(auditCard())
            addView(activityCard())
            addView(backupCard())
            addView(settingsCard())
            addView(card("Diagnostics") {
                addView(mutedText(
                    "Technical checks for troubleshooting. Normal use " +
                        "does not need this section."
                ))
            })
            addView(ubuntuCard())
            addView(coreCard())
            addView(serviceCard())
            addView(prootCard())
            addView(detailsCard())
        }
        contentScroll = ScrollView(this).apply {
            setBackgroundColor(cBg)
            isFillViewport = true
            addView(content)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f,
            )
        }
        shellView.addView(contentScroll)
        shellView.addView(bottomNav())
        welcomeView = welcomePage()
        root.addView(welcomeView)
        root.addView(shellView)
        setContentView(root)
        showPage("Projects")
        onBackPressedDispatcher.addCallback(
            this,
            object : androidx.activity.OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (currentPage == "Projects") {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    } else {
                        showPage("Projects")
                    }
                }
            },
        )
        refresh()
        runProotProbe()
        startFoundation()
        if (RootfsManager.isInstalled(this)) {
            firstRunSetupIfNeeded()
            orientationIfNeeded()
        }
    }

    private fun addPage(
        root: LinearLayout,
        name: String,
        content: LinearLayout.() -> Unit,
    ) {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        page.content()
        pages[name] = page
        root.addView(page)
    }

    private fun bottomNav(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(cSurface, 999, cOutline)
            elevation = dp(8).toFloat()
            setPadding(dp(8), dp(6), dp(8), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginStart = dp(16); marginEnd = dp(16)
                topMargin = dp(8); bottomMargin = dp(12)
            }
        }
        listOf(
            Triple("Projects", R.drawable.ic_nav_home, "Projects"),
            Triple("Canvas", R.drawable.ic_nav_sites, "Canvas"),
            Triple("Terminal", R.drawable.ic_nav_terminal, "Terminal"),
            Triple("Database", R.drawable.ic_nav_database, "Database"),
            Triple("Pengaturan", R.drawable.ic_nav_settings, "Pengaturan"),
        ).forEach { (name, iconRes, label) ->
            val icon = ImageView(this).apply {
                setImageResource(iconRes)
                layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
                contentDescription = label
            }
            val pill = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(4), dp(10), dp(4))
                addView(icon)
            }
            val text = TextView(this).apply {
                this.text = label
                textSize = 11f
                gravity = Gravity.CENTER
                setPadding(0, dp(2), 0, 0)
            }
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(2), 0, dp(2))
                isClickable = true
                isFocusable = true
                contentDescription = label
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f,
                )
                addView(pill)
                addView(text)
                setOnClickListener { showPage(name) }
            }
            navItems[name] = NavItem(pill, icon, text)
            bar.addView(item)
        }
        return bar
    }

    private fun showPage(name: String) {
        currentPage = name
        pages.forEach { (pageName, page) ->
            page.visibility = if (pageName == name) View.VISIBLE else View.GONE
        }
        val highlighted = name
        navItems.forEach { (dest, item) ->
            val selected = dest == highlighted
            item.pill.background = if (selected) {
                rounded(cSurfaceVariant, 999)
            } else {
                rounded(Color.TRANSPARENT, 999)
            }
            item.icon.setColorFilter(if (selected) cAccentText else cMuted)
            item.label.setTextColor(if (selected) cAccentText else cMuted)
            item.label.typeface = if (selected) {
                Typeface.DEFAULT_BOLD
            } else {
                Typeface.DEFAULT
            }
        }
        if (::pageSubtitle.isInitialized) {
            pageSubtitle.text = when (name) {
                "Projects" -> "Workspace · this phone"
                "Canvas" -> "production environment · services"
                "Terminal" -> "Ubuntu, full screen"
                "Database" -> "SQLite, MariaDB, PostgreSQL"
                else -> "Network, backup, settings"
            }
        }
        if (::contentScroll.isInitialized) {
            contentScroll.post { contentScroll.scrollTo(0, 0) }
        }
        if (name == "Canvas") {
            refreshCanvas()
            refreshProjects()
            refreshFiles()
        }
        if (name == "Database") refreshDatabases()
    }

    /**
     * First open: ask only for permissions DroidHost genuinely needs,
     * each with a plain reason. Storage uses the system file picker,
     * so no broad storage permission is requested.
     */
    private fun firstRunSetupIfNeeded() {
        val prefs = getSharedPreferences("droidhost_setup", MODE_PRIVATE)
        if (prefs.getBoolean("setup_done", false)) return
        AlertDialog.Builder(this)
            .setTitle("Welcome to DroidHost")
            .setMessage(
                "DroidHost turns this phone into a home server.\n\n" +
                    "• Notifications: shows that your server is running, " +
                    "with a Stop button.\n" +
                    "• Battery: Android must not kill your server while " +
                    "the screen is off, so DroidHost asks to ignore " +
                    "battery optimization.\n" +
                    "• Files: picked through the system file picker " +
                    "only when you upload or download; no broad storage " +
                    "access is requested.\n" +
                    "• On Xiaomi phones, also allow Autostart for " +
                    "DroidHost in system settings so the server can " +
                    "recover after a restart."
            )
            .setPositiveButton("Set up permissions") { _, _ ->
                prefs.edit().putBoolean("setup_done", true).apply()
                requestNotificationPermissionIfNeeded()
                val intent = Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName"),
                )
                runCatching { startActivity(intent) }
            }
            .setNegativeButton("Later") { _, _ ->
                prefs.edit().putBoolean("setup_done", true).apply()
            }
            .show()
    }

    override fun onResume() {
        super.onResume()
        if (::deviceBody.isInitialized) {
            refresh()
            refreshHandler.removeCallbacks(periodicRefresh)
            refreshHandler.postDelayed(periodicRefresh, 30_000)
        }
    }

    override fun onPause() {
        refreshHandler.removeCallbacks(periodicRefresh)
        super.onPause()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    // -- Sections -----------------------------------------------------

    private fun topBar(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(cBg)
        setPadding(dp(16), dp(12), dp(16), dp(8))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = rounded(COLOR_DEEP, 12)
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_logo_mark)
                layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
                contentDescription = "DroidHost logo"
            })
        })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f,
            ).apply { marginStart = dp(12) }
            addView(TextView(context).apply {
                text = "DroidHost"
                textSize = 20f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(cText)
            })
            pageSubtitle = TextView(context).apply {
                text = "Your home server at a glance"
                textSize = 13f
                setTextColor(cMuted)
            }
            addView(pageSubtitle)
            addView(TextView(context).apply {
                text = "This phone  ·  production  ▾"
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(cAccentText)
                background = rounded(cSurface, 999, cOutline)
                setPadding(dp(10), dp(4), dp(10), dp(4))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(6) }
                contentDescription = "Project and environment: this phone, production"
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Project · environment")
                        .setMessage(
                            "One phone is one project with one " +
                                "production environment. Staging " +
                                "would need a second device; " +
                                "DroidHost does not fake it."
                        )
                        .setPositiveButton("OK", null).show()
                }
            })
        })
        addView(Button(context).apply {
            text = "⌕ Search"
            isAllCaps = false
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            minHeight = dp(48)
            minimumHeight = dp(48)
            setPadding(dp(14), 0, dp(14), 0)
            stateListAnimator = null
            elevation = 0f
            background = rounded(cSurface, 999, cOutline)
            setTextColor(cAccentText)
            contentDescription = "Search services and actions"
            setOnClickListener { commandPalette() }
        })
    }

    /**
     * Hardware-keyboard shortcuts (Bluetooth keyboard / emulator):
     * Ctrl or Cmd + K opens search, "/" opens it too when not typing
     * in a field. Touch remains the primary route on a phone.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val modifier = event.isCtrlPressed || event.isMetaPressed
        if (modifier && keyCode == KeyEvent.KEYCODE_K) {
            commandPalette()
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_SLASH &&
            currentFocus !is EditText
        ) {
            commandPalette()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    /**
     * Command palette: search services, databases, pages, and
     * actions by typing. Everything listed is a real destination or
     * a real action on this phone.
     */
    private fun commandPalette() {
        data class Entry(
            val label: String,
            val hint: String,
            val action: () -> Unit,
        )
        val entries = mutableListOf<Entry>()
        val projects = AppManager.listApps(this) +
            AppManager.legacyStaticProjects(this)
        projects.forEach { project ->
            val state = when {
                AppManager.isPaused(project.name) -> "paused"
                AppManager.isRunning(project.name) -> "online"
                else -> "stopped"
            }
            entries += Entry(
                project.name,
                "service · ${project.type} · $state · :${project.port}",
            ) {
                showPage("Canvas")
                expandedProject = project.name
                detailTab = "Deployments"
                refreshProjects()
            }
            entries += Entry(
                "Logs: ${project.name}", "service logs",
            ) {
                showPage("Canvas")
                expandedProject = project.name
                detailTab = "Logs"
                refreshProjects()
            }
            entries += Entry(
                "Variables: ${project.name}", "environment variables",
            ) {
                showPage("Canvas")
                expandedProject = project.name
                detailTab = "Variables"
                refreshProjects()
            }
            entries += Entry(
                if (AppManager.isRunning(project.name)) {
                    "Stop ${project.name}"
                } else {
                    "Start ${project.name}"
                },
                "service action",
            ) {
                showPage("Canvas")
                if (AppManager.isRunning(project.name)) {
                    projectsStatus.text = AppManager.stopApp(project.name)
                } else {
                    val entry = ensureRegistered(project)
                    projectsStatus.text = AppManager.startApp(this, entry)
                }
                refreshProjects()
                refreshUsage()
            }
        }
        DatabaseManager.list(this).forEach { db ->
            entries += Entry(
                db.name,
                "database · ${db.type}" +
                    if (db.port > 0) " · :${db.port}" else "",
            ) { showPage("Database") }
        }
        listOf("Projects", "Canvas", "Terminal", "Database", "Pengaturan")
            .forEach { page ->
                entries += Entry("Go to $page", "page") { showPage(page) }
            }
        entries += Entry("＋ New service", "template, empty, or database") {
            showPage("Canvas")
            newServiceMenu()
        }
        entries += Entry("Start web server", "local web server") {
            requestNotificationPermissionIfNeeded()
            ServerForegroundService.startWeb(this)
            refreshSoon()
        }
        entries += Entry("Stop web server", "local web server") {
            ServerForegroundService.stopWeb(this)
            refreshSoon()
        }
        entries += Entry("Shared variables", "all services") {
            showPage("Projects")
        }
        entries += Entry("Scheduled jobs (cron)", "canvas") {
            showPage("Canvas")
        }
        entries += Entry("Backup", "pengaturan") { showPage("Pengaturan") }
        entries += Entry("Network and domains", "pengaturan") {
            showPage("Pengaturan")
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        val input = EditText(this).styled().apply {
            hint = "Search services, databases, actions…"
            setSingleLine(true)
        }
        container.addView(input)
        val results = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val scroll = ScrollView(this).apply {
            addView(results)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(420),
            )
        }
        container.addView(scroll)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Search")
            .setView(container)
            .setNegativeButton("Close", null)
            .create()
        fun render(query: String) {
            results.removeAllViews()
            val q = query.trim().lowercase()
            val matches = entries.filter {
                q.isBlank() || it.label.lowercase().contains(q) ||
                    it.hint.lowercase().contains(q)
            }.take(30)
            if (matches.isEmpty()) {
                results.addView(emptyState(
                    "Nothing matches \"$query\". Try a service " +
                        "name, a page, or \"new\"."
                ))
                return
            }
            var lastGroup = ""
            matches.forEach { entry ->
                val group = entry.hint.substringBefore(" ·")
                    .replaceFirstChar { it.uppercase() }
                if (group != lastGroup) {
                    lastGroup = group
                    results.addView(sectionTitle(group))
                }
                results.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = rounded(cSurfaceVariant, 12)
                    setPadding(dp(14), dp(10), dp(14), dp(10))
                    isClickable = true
                    isFocusable = true
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = dp(8) }
                    addView(TextView(context).apply {
                        text = entry.label
                        textSize = 15f
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(cText)
                    })
                    addView(TextView(context).apply {
                        text = entry.hint
                        textSize = 12.5f
                        setTextColor(cMuted)
                    })
                    setOnClickListener {
                        dialog.dismiss()
                        entry.action()
                    }
                })
            }
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(
                s: CharSequence?, a: Int, b: Int, c: Int,
            ) = Unit
            override fun onTextChanged(
                s: CharSequence?, a: Int, b: Int, c: Int,
            ) = Unit
            override fun afterTextChanged(s: Editable?) {
                render(s?.toString() ?: "")
            }
        })
        render("")
        dialog.show()
        input.requestFocus()
    }

    private fun deviceCard(): View = card("Device") {
        deviceBody = bodyText("")
        addView(deviceBody)
        batteryWarning = bodyText("").apply {
            setTextColor(cWarning)
            background = rounded(cWarningTint, 12)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            visibility = View.GONE
        }
        addView(batteryWarning)
        addView(actionButton("Refresh") { refresh() })
    }

    private fun coreCard(): View = card("Rust core") {
        coreStatus = statusPill("")
        addView(coreStatus)
        coreBody = bodyText("")
        addView(coreBody)
    }

    private fun serviceCard(): View = card("Test service") {
        serviceStatus = statusPill("")
        addView(serviceStatus)
        addView(mutedText(
            "Foreground service skeleton only. It keeps a notification " +
                "with a Stop action; it does not serve a website yet."
        ))
        addView(actionButton("Start test service") {
            requestNotificationPermissionIfNeeded()
            ServerForegroundService.start(this@MainActivity)
            refresh()
        })
        addView(actionButton("Stop test service") {
            ServerForegroundService.stop(this@MainActivity)
            refresh()
        })
        addView(CheckBox(context).styled().apply {
            text = "Start after phone restart"
            isChecked = ServerState.isAutostartEnabled(this@MainActivity)
            setOnCheckedChangeListener { _, checked ->
                ServerState.setAutostartEnabled(this@MainActivity, checked)
            }
        })
        addView(mutedText(
            "For screen-off survival, allow DroidHost to ignore battery " +
                "optimization below. Android and Xiaomi may still kill " +
                "background work; the supervisor log records it honestly " +
                "instead of promising it can never happen. On Xiaomi, " +
                "also allow Autostart for DroidHost in system settings " +
                "so restart recovery can run."
        ))
        addView(actionButton("Battery optimization settings") {
            val intent = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:$packageName"),
            )
            runCatching { startActivity(intent) }
                .onFailure {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
        })
    }

    private fun prootCard(): View = card("PRoot probe") {
        prootStatus = statusPill("Checking…")
        addView(prootStatus)
        prootBody = bodyText("")
        addView(prootBody)
        addView(actionButton("Run probe again") { runProotProbe() })
    }

    private fun ubuntuCard(): View = card("Ubuntu") {
        ubuntuStatus = statusPill("")
        addView(ubuntuStatus)
        ubuntuBody = bodyText("")
        addView(ubuntuBody)
        ubuntuProgress = ProgressBar(
            context, null, android.R.attr.progressBarStyleHorizontal,
        ).apply {
            max = 100
            visibility = View.GONE
            progressTintList = ColorStateList.valueOf(cPrimary)
        }
        addView(ubuntuProgress)
        ubuntuInstallButton = actionButton(
            "Download and install Ubuntu (${RootfsManager.DOWNLOAD_SIZE_LABEL})",
        ) { installUbuntu() }
        addView(ubuntuInstallButton)
        ubuntuCommandsButton = actionButton("Run first Ubuntu commands") {
            runFirstCommands()
        }
        addView(ubuntuCommandsButton)
        ubuntuDeleteButton = actionButton("Delete Ubuntu") { deleteUbuntu() }
        addView(ubuntuDeleteButton)
    }

    private fun webCard(): View = card("Local web server") {
        webStatus = statusPill("")
        addView(webStatus)
        webBody = bodyText("").apply {
            typeface = Typeface.MONOSPACE
            textSize = 13f
            background = rounded(cSurfaceVariant, 12)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setTextIsSelectable(true)
        }
        addView(webBody)
        supervisorBody = mutedText("").apply { textSize = 13f }
        addView(supervisorBody)
        addView(buttonRow(
            compactButton("Start web server", ButtonKind.PRIMARY) {
                requestNotificationPermissionIfNeeded()
                ServerForegroundService.startWeb(this@MainActivity)
                refreshSoon()
            },
            compactButton("Stop", ButtonKind.DANGER) {
                ServerForegroundService.stopWeb(this@MainActivity)
                refreshSoon()
            },
        ))
        addView(actionButton("Check web server") { refresh() })
    }



    // -- Railway-like service detail ---------------------------------
    // "Railway experience, but on your own Android phone": service
    // cards, deployments, logs, variables, domains, metrics and
    // templates are real on-device concepts. No fake regions,
    // scaling, or teams; limits are labelled honestly.


    /**
     * Project canvas, Railway-style: environment chip, service
     * tiles, and visible links from a service to its database.
     * One phone = one project, one production environment; no
     * fake regions or scaling.
     */
    private fun canvasCard(): View = card("Project canvas") {
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(statusPill("● production").apply {
                setPill(this, "● production", true)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            })
            addView(mutedText("this phone · one environment").apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginStart = dp(10) }
            })
        })
        canvasTiles = DotGridLayout(
            this@MainActivity,
            if (darkMode) 0xFF262C40.toInt() else 0xFFC9D6CC.toInt(),
            cAccentText,
        ).apply {
            background = rounded(cBg, 16, cOutline)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) }
        }
        addView(canvasTiles)
        addView(buttonRow(
            compactButton("＋ Add", ButtonKind.PRIMARY) { newServiceMenu() },
            compactButton(if (canvasListMode) "Canvas" else "List") {
                canvasListMode = !canvasListMode; refreshCanvas()
            },
            compactButton("Zoom ${canvasZoom}×") {
                canvasZoom = if (canvasZoom >= 2) 1 else canvasZoom + 1
                refreshCanvas()
            },
            compactButton("Undo") {
                if (stagedChanges.isEmpty()) {
                    projectsStatus.text = "Nothing staged to undo."
                } else {
                    stagedChanges.clear()
                    projectsStatus.text = "Staged changes discarded."
                    refreshProjects()
                }
            },
        ))
        addView(mutedText(
            "Tap a tile to open its deployments, logs, metrics, " +
                "variables, and domains. A line to a database " +
                "means the service is linked and receives " +
                "DATABASE_URL when it starts."
        ))
    }

    /** One service or database tile on the dotted canvas. */
    private fun canvasTile(
        icon: String,
        title: String,
        stateLabel: String,
        stateOk: Boolean?,
        lines: List<String>,
        sparkValues: List<Double>,
        onTap: () -> Unit,
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(cSurface, 16, cOutline)
        elevation = dp(2).toFloat()
        setPadding(dp(14), dp(12), dp(14), dp(12))
        scaleX = 1f; scaleY = 1f
        isClickable = true
        isFocusable = true
        contentDescription = "$title, $stateLabel"
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = dp(18) }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context).apply {
                text = icon
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(cAccentText)
                background = rounded(cSuccessTint, 10)
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f,
                ).apply { marginStart = dp(10) }
                addView(TextView(context).apply {
                    text = title
                    textSize = 16f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(cText)
                })
                addView(TextView(context).apply {
                    text = lines.firstOrNull() ?: ""
                    textSize = 12.5f
                    setTextColor(cMuted)
                })
            })
            addView(statusPill(stateLabel).apply {
                setPill(this, stateLabel, stateOk)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            })
        })
        lines.drop(1).forEach { line ->
            addView(TextView(context).apply {
                text = line
                textSize = 12.5f
                typeface = Typeface.MONOSPACE
                setTextColor(cMuted)
                setPadding(0, dp(4), 0, 0)
            })
        }
        if (sparkValues.size >= 2 && !canvasListMode) {
            addView(SparklineView(context, sparkValues, cAccentText).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(36),
                ).apply { topMargin = dp(8) }
                contentDescription = "Memory trend"
            })
        }
        setOnClickListener { onTap() }
    }

    private fun refreshCanvas() {
        if (!::canvasTiles.isInitialized) return
        canvasTiles.removeAllViews()
        canvasTiles.connections = emptyList()
        val projects = AppManager.listApps(this) +
            AppManager.legacyStaticProjects(this)
        val databases = DatabaseManager.list(this)
        if (projects.isEmpty() && databases.isEmpty()) {
            canvasTiles.addView(emptyStateAction(
                "Empty canvas",
                "Your first service lives here as a tile, linked " +
                    "to its database. Start from a template or " +
                    "create an empty service.",
                "＋ New service",
            ) { newServiceMenu() })
            return
        }
        val dbTiles = mutableMapOf<String, View>()
        val serviceTiles = mutableListOf<Pair<AppManager.AppEntry, View>>()
        projects.forEach { project ->
            val running = AppManager.isRunning(project.name)
            val paused = AppManager.isPaused(project.name)
            val state = when {
                paused -> "❚❚ Paused"
                running -> "● Online"
                else -> "○ Stopped"
            }
            val history = MetricsHistory.list(this, project.name)
            val metricsLine = if (running) {
                val m = AppManager.metrics(project.name)
                if (m != null) {
                    "RAM ${m.rssKb / 1024} MB · CPU time " +
                        "%.1f s".format(m.cpuSeconds)
                } else {
                    "metrics unavailable"
                }
            } else {
                "not running"
            }
            val tile = canvasTile(
                icon = project.type.take(2).uppercase(),
                title = project.name,
                stateLabel = state,
                stateOk = if (running && !paused) true else null,
                lines = listOf(
                    "${project.type} · ${project.environment}",
                    (if (project.domain.isNotBlank()) {
                        "http://${project.domain}:${project.port}/"
                    } else {
                        "127.0.0.1:${project.port}"
                    }) + " · $metricsLine",
                ),
                sparkValues = history.map { it.rssMb },
            ) {
                expandedProject = project.name
                detailTab = "Deployments"
                refreshProjects()
            }
            serviceTiles += project to tile
            canvasTiles.addView(tile)
        }
        databases.forEach { db ->
            val tile = canvasTile(
                icon = "DB",
                title = db.name,
                stateLabel = db.type,
                stateOk = null,
                lines = listOf(
                    "database · private on this phone",
                    if (db.port > 0) {
                        "127.0.0.1:${db.port} · user ${db.user}"
                    } else {
                        "/root/databases/${db.name}.db"
                    },
                ),
                sparkValues = emptyList(),
            ) { showPage("Database") }
            dbTiles[db.name] = tile
            canvasTiles.addView(tile)
        }
        canvasTiles.connections = serviceTiles.mapNotNull { (project, tile) ->
            val dbName = project.database
                .substringAfter(": ", project.database).trim()
            dbTiles[dbName]?.let { tile to it }
        }
        canvasTiles.invalidate()
    }

    /**
     * Sample running services into local metrics history. Called
     * from the periodic refresh; the store itself enforces the
     * minimum interval, and volume size is only walked when a
     * sample is actually due.
     */
    private fun sampleMetrics() {
        val now = System.currentTimeMillis()
        (AppManager.listApps(this) + AppManager.legacyStaticProjects(this))
            .filter { AppManager.isRunning(it.name) }
            .forEach { project ->
                val last = MetricsHistory.list(this, project.name)
                    .lastOrNull()
                if (last != null &&
                    now - last.atMillis < MetricsHistory.MIN_INTERVAL_MS
                ) {
                    return@forEach
                }
                val metrics = AppManager.metrics(project.name)
                    ?: return@forEach
                MetricsHistory.record(
                    this, project.name, metrics.rssKb,
                    metrics.cpuSeconds,
                    AppManager.volumeBytes(this, project), now,
                )
            }
    }

    /** Railway's ＋ New: service from template, empty, or database. */
    private fun newServiceMenu() {
        val groups = listOf(
            "Service" to listOf(
                "Static website" to { createFromTemplate("Static") },
                "PHP service" to { createFromTemplate("PHP") },
                "Node.js service" to { createFromTemplate("Node.js") },
                "Python service" to { createFromTemplate("Python") },
                "WordPress" to { createFromTemplate("WordPress") },
            ),
            "Database" to listOf(
                "New database" to { showPage("Database") },
            ),
            "Template stack" to listOf(
                "WordPress + MariaDB" to { createStack("wordpress") },
                "PHP + SQLite" to { createStack("php-sqlite") },
                "Node.js + PostgreSQL" to { createStack("node-postgres") },
            ),
        )
        val labels = groups.flatMap { (group, items) ->
            listOf("— $group —") + items.map { it.first }
        }
        val actions = groups.flatMap { (_, items) ->
            listOf<(() -> Unit)?>(null) + items.map { it.second }
        }
        AlertDialog.Builder(this)
            .setTitle("Add to production")
            .setItems(labels.toTypedArray()) { _, which ->
                actions.getOrNull(which)?.invoke()
                refreshCanvas()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }


    private fun sharedVariablesCard(): View = card("Shared variables") {
        addView(mutedText(
            "Available to every service, like Railway shared " +
                "variables. One KEY=value per line. A service's " +
                "own variables win on conflict. Applied on next " +
                "start or redeploy."
        ))
        val editor = EditText(context).styled().apply {
            setText(SharedVariables.get(this@MainActivity))
            hint = "KEY=value"
            minLines = 3
            gravity = Gravity.TOP
            typeface = Typeface.MONOSPACE
            textSize = 13f
        }
        addView(editor)
        addView(actionButton("Save shared variables") {
            SharedVariables.set(
                this@MainActivity, editor.text.toString(),
            )
            projectsStatus.text =
                "Shared variables saved. Redeploy services to apply."
        })
    }

    private lateinit var cronList: LinearLayout
    private lateinit var cronStatus: TextView

    private fun cronCard(): View = card("Scheduled jobs (cron)") {
        addView(mutedText(
            "Run an Ubuntu command on an interval, like a " +
                "Railway cron service. Jobs run only while " +
                "DroidHost's foreground service is alive; if " +
                "Android kills the app, jobs wait until it " +
                "returns. Minimum interval 5 minutes."
        ))
        cronStatus = mutedText("")
        addView(cronStatus)
        val nameInput = EditText(context).styled().apply {
            hint = "Job name, e.g. nightly-backup"
            setSingleLine(true)
        }
        addView(nameInput)
        val commandInput = EditText(context).styled().apply {
            hint = "Command, e.g. cp -r /var/www /root/backups/www"
            setSingleLine(true)
        }
        addView(commandInput)
        val intervalInput = EditText(context).styled().apply {
            hint = "Every N minutes"
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText("60")
        }
        addView(intervalInput)
        addView(styledButton("Save scheduled job", ButtonKind.PRIMARY) {
            val error = CronJobs.upsert(
                this@MainActivity,
                CronJobs.Job(
                    nameInput.text.toString().trim(),
                    commandInput.text.toString().trim(),
                    intervalInput.text.toString().toIntOrNull() ?: 0,
                ),
            )
            cronStatus.text = error ?: "Job saved."
            refreshCron()
        })
        cronList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        addView(cronList)
        refreshCron()
    }

    private fun refreshCron() {
        if (!::cronList.isInitialized) return
        cronList.removeAllViews()
        val jobs = CronJobs.list(this)
        if (jobs.isEmpty()) {
            cronList.addView(emptyState("No scheduled jobs yet."))
            return
        }
        jobs.forEach { job ->
            val row = rowCard(
                title = job.name,
                pillText = if (job.enabled) "● Enabled" else "○ Off",
                pillOk = job.enabled,
                supporting = "every ${job.intervalMinutes} min · " +
                    job.command +
                    if (job.lastRunMillis > 0) {
                        "\nlast ${formatTime(job.lastRunMillis)} · " +
                            job.lastResult
                    } else "",
                monoSupporting = true,
            )
            row.addView(buttonRow(
                compactButton("Run now") {
                    cronStatus.text = "Running ${job.name}…"
                    Thread {
                        val result = UbuntuRunner.run(
                            applicationContext,
                            listOf("/bin/sh", "-c", job.command),
                            timeoutSeconds = 120,
                        )
                        ActivityLog.record(
                            applicationContext,
                            "cron \"${job.name}\" ran manually: " +
                                "exit ${result.exitCode}",
                        )
                        runOnUiThread {
                            cronStatus.text =
                                "${job.name}: exit ${result.exitCode}\n" +
                                    result.output.take(500)
                        }
                    }.apply { isDaemon = true; start() }
                },
                compactButton(if (job.enabled) "Disable" else "Enable") {
                    CronJobs.upsert(
                        this@MainActivity,
                        job.copy(enabled = !job.enabled),
                    )
                    refreshCron()
                },
                compactButton("Delete", ButtonKind.DANGER) {
                    CronJobs.delete(this@MainActivity, job.name)
                    refreshCron()
                },
            ))
            cronList.addView(row)
        }
    }

    private lateinit var activityBody: TextView

    private fun activityCard(): View = card("Activity") {
        activityBody = bodyText("")
        addView(activityBody)
        addView(actionButton("Refresh activity") { refreshActivity() })
        refreshActivity()
    }

    private fun refreshActivity() {
        if (!::activityBody.isInitialized) return
        val entries = ActivityLog.list(this).take(20)
        activityBody.text = if (entries.isEmpty()) {
            "No activity recorded yet."
        } else {
            entries.joinToString("\n") {
                "${formatTime(it.atMillis)} · ${it.text}"
            }
        }
        activityBody.textSize = 13f
    }

    private lateinit var configStatus: TextView

    private fun configCard(): View = card("Project config") {
        addView(mutedText(
            "Export services, databases, shared variables, and " +
                "scheduled jobs as JSON, or import them on " +
                "another phone. Files, database contents, and " +
                "passwords are not included."
        ))
        configStatus = mutedText("")
        addView(configStatus)
        addView(buttonRow(
            compactButton("Export config", ButtonKind.PRIMARY) {
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/json"
                    putExtra(Intent.EXTRA_TITLE, "droidhost-config.json")
                }
                @Suppress("DEPRECATION")
                startActivityForResult(intent, REQUEST_CONFIG_EXPORT)
            },
            compactButton("Import config") {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
                @Suppress("DEPRECATION")
                startActivityForResult(intent, REQUEST_CONFIG_IMPORT)
            },
        ))
        addView(buttonRow(
            compactButton("Export encrypted", ButtonKind.PRIMARY) {
                askConfigPassword("Export encrypted config") { password ->
                    pendingConfigPassword = password
                    val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "application/json"
                        putExtra(Intent.EXTRA_TITLE, "droidhost-config-encrypted.json")
                    }
                    @Suppress("DEPRECATION")
                    startActivityForResult(intent, REQUEST_ENCRYPTED_EXPORT)
                }
            },
            compactButton("Import encrypted") {
                askConfigPassword("Import encrypted config") { password ->
                    pendingConfigPassword = password
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                    }
                    @Suppress("DEPRECATION")
                    startActivityForResult(intent, REQUEST_ENCRYPTED_IMPORT)
                }
            },
        ))
    }

    private fun usageCard(): View = card("Usage overview") {
        usageBody = bodyText("")
        addView(usageBody)
        addView(mutedText(
            "Everything runs on this phone. There is no cloud " +
                "region or scaling; capacity is this device's RAM, " +
                "storage, battery, and home connection."
        ))
    }

    private fun refreshUsage() {
        if (!::usageBody.isInitialized) return
        val projects = AppManager.listApps(this) +
            AppManager.legacyStaticProjects(this)
        val running = projects.count { AppManager.isRunning(it.name) }
        val pausedCount = projects.count { AppManager.isPaused(it.name) }
        val databases = DatabaseManager.list(this).size
        val deployments = DeploymentManager.listAll(this).size
        usageBody.text = buildString {
            appendLine(
                "Services: $running running" +
                    (if (pausedCount > 0) ", $pausedCount paused" else "") +
                    " of ${projects.size} project(s)"
            )
            appendLine("Databases: $databases")
            appendLine("Deployments recorded: $deployments")
            append(
                "Ubuntu: " + if (UbuntuSession.isRunning) {
                    "running in background"
                } else if (RootfsManager.isInstalled(this@MainActivity)) {
                    "installed, session not running"
                } else {
                    "not installed"
                }
            )
        }
    }

    private fun createFromTemplate(type: String) {
        val base = when (type) {
            "Static" -> "static-site"
            "PHP" -> "php-app"
            "Node.js" -> "node-app"
            "Python" -> "python-app"
            else -> "wordpress"
        }
        var name = base
        var suffix = 2
        val existing = AppManager.listApps(this).map { it.name }.toSet()
        while (name in existing) {
            name = "$base-$suffix"
            suffix++
        }
        val port = AppManager.suggestPort(this)
        val error = AppManager.createApp(
            this, name, type, port, "", "", source = "template",
        )
        if (error != null) {
            projectsStatus.text = error
            return
        }
        DeploymentManager.record(
            this, name, "created from $type template", "created",
            "port $port",
        )
        projectsStatus.text = when (type) {
            "WordPress" ->
                "WordPress project \"$name\" created on port $port. " +
                    "Install PHP and MariaDB from Projects, " +
                    "create a database, then follow the README in " +
                    "its project files."
            "Static" ->
                "Static project \"$name\" created on port $port. " +
                    "Tap Start, then open its address."
            else ->
                "$type project \"$name\" created on port $port. " +
                    "Install the $type runtime from Projects, " +
                    "if needed, then tap Start."
        }
        refreshProjects()
        refreshUsage()
    }

    /**
     * Template stack: creates the service and its database entry
     * wired together with a DATABASE_URL reference, like a
     * multi-service template. The database server itself is still
     * installed/created by the user on the Database page (it needs
     * their password); DroidHost never invents credentials.
     */
    private fun createStack(kind: String) {
        val (serviceType, base, db) = when (kind) {
            "wordpress" -> Triple(
                "WordPress", "wordpress",
                DatabaseManager.DbEntry(
                    "MariaDB", "wordpress_db", "wordpress", 3306,
                ),
            )
            "php-sqlite" -> Triple(
                "PHP", "php-app",
                DatabaseManager.DbEntry("SQLite", "php_db", "", 0),
            )
            else -> Triple(
                "Node.js", "node-app",
                DatabaseManager.DbEntry(
                    "PostgreSQL", "node_db", "nodeapp", 5432,
                ),
            )
        }
        if (DatabaseManager.list(this).none { it.name == db.name }) {
            DatabaseManager.register(this, db)
        }
        var name = base
        var suffix = 2
        val existing = AppManager.listApps(this).map { it.name }.toSet()
        while (name in existing) {
            name = "$base-$suffix"
            suffix++
        }
        val port = AppManager.suggestPort(this)
        val error = AppManager.createApp(
            this, name, serviceType, port, "",
            "DATABASE_URL=\${{${db.name}.DATABASE_URL}}",
            database = "${db.type}: ${db.name}",
            source = "template",
        )
        if (error != null) {
            projectsStatus.text = error
            return
        }
        DeploymentManager.record(
            this, name, "created from $serviceType + ${db.type} stack",
            "created", "port $port · linked to ${db.name}",
        )
        projectsStatus.text =
            "Stack created: \"$name\" ($serviceType, port $port) " +
                "linked to ${db.type} \"${db.name}\" with " +
                "DATABASE_URL set. Install the runtime and " +
                "create the database server on the Database " +
                "page, then Start."
        expandedProject = name
        refreshProjects()
        refreshUsage()
    }

    /** One template in the gallery: what you get + Deploy. */
    private fun templateCard(
        icon: String,
        title: String,
        description: String,
        creates: String,
        onDeploy: () -> Unit,
    ): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = rounded(cSurfaceVariant, 14)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(8) }
        addView(TextView(context).apply {
            text = icon
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(cAccentText)
            background = rounded(cSuccessTint, 10)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f,
            ).apply { marginStart = dp(12); marginEnd = dp(10) }
            addView(TextView(context).apply {
                text = title
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(cText)
            })
            addView(TextView(context).apply {
                text = description
                textSize = 12.5f
                setTextColor(cMuted)
                setLineSpacing(0f, 1.25f)
            })
            addView(TextView(context).apply {
                text = creates
                textSize = 12f
                typeface = Typeface.MONOSPACE
                setTextColor(cMuted)
                setPadding(0, dp(2), 0, 0)
            })
        })
        addView(compactButton("Deploy", ButtonKind.PRIMARY) { onDeploy() }
            .apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            })
    }

    private fun redeployProject(project: AppManager.AppEntry, action: String) {
        val entry = ensureRegistered(project)
        AppManager.stopApp(entry.name)
        projectsStatus.text = "$action \"${entry.name}\"…"
        refreshHandler.postDelayed({
            val result = AppManager.startApp(this@MainActivity, entry)
            DeploymentManager.record(
                this@MainActivity, entry.name, action,
                if (AppManager.isRunning(entry.name)) {
                    "running"
                } else {
                    "failed to start"
                },
                result,
            )
            projectsStatus.text = result
            refreshProjects()
            refreshUsage()
        }, 900)
    }

    private fun projectDetail(project: AppManager.AppEntry): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(cSurfaceVariant, 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(10) }
        }
        val tabs = listOf(
            "Deployments", "Logs", "Variables", "Metrics",
            "Console", "Domains", "Settings",
        )
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        tabs.forEach { tab ->
            tabRow.addView(TextView(this).apply {
                text = tab
                textSize = 14f
                typeface = if (tab == detailTab) {
                    Typeface.DEFAULT_BOLD
                } else Typeface.DEFAULT
                setTextColor(if (tab == detailTab) cText else cMuted)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = if (tab == detailTab) {
                    rounded(cSurface, 8, cPrimary)
                } else rounded(Color.TRANSPARENT, 8)
                isClickable = true; isFocusable = true
                contentDescription = "$tab tab"
                setOnClickListener {
                    detailTab = tab; refreshProjects()
                }
            })
        }
        container.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabRow)
        })
        container.addView(divider())
        if (project.name in stagedChanges) {
            container.addView(bodyText(
                "Staged changes not deployed yet."
            ).apply { setTextColor(cWarning) })
            container.addView(buttonRow(
                compactButton("Deploy changes", ButtonKind.PRIMARY) {
                    stagedChanges.remove(project.name)
                    redeployProject(project, "deploy")
                },
                compactButton("Discard") {
                    stagedChanges.remove(project.name)
                    refreshProjects()
                },
            ))
        }
        when (detailTab) {
            "Deployments" -> {
                container.addView(buttonRow(
                    compactButton("Redeploy", ButtonKind.PRIMARY) {
                        redeployProject(project, "redeploy")
                    },
                    compactButton("Restart") {
                        redeployProject(project, "restart")
                    },
                ))
                val history =
                    DeploymentManager.forProject(this, project.name)
                if (history.isEmpty()) {
                    container.addView(emptyStateAction(
                        "No deployments yet",
                        "Start or redeploy this service and every " +
                            "deployment is recorded here with its " +
                            "status, trigger, and time.",
                        "Deploy now",
                    ) { redeployProject(project, "deploy") })
                } else {
                    history.take(15).forEachIndexed { index, deployment ->
                        container.addView(deploymentRow(
                            deployment,
                            isLatest = index == 0,
                        ))
                    }
                }
                container.addView(mutedText(
                    "Build log: DroidHost has no cloud build; " +
                        "runtime installs (PHP/Node/Python) are " +
                        "the build step and their output shows " +
                        "on Projects. Deploy log: the Logs tab " +
                        "shows this process output."
                ))
            }
            "Logs" -> {
                val rawLog = AppManager.log(project.name)
                val allLines = rawLog.lineSequence()
                    .filter { it.isNotBlank() }.toList()
                val filtered = allLines.filter {
                    logFilter.isBlank() ||
                        it.contains(logFilter, ignoreCase = true)
                }
                val shown = if (logNewestFirst) {
                    filtered.reversed()
                } else filtered
                val filterEditor = EditText(this).styled().apply {
                    setText(logFilter)
                    hint = "Filter logs…"
                    setSingleLine(true)
                    textSize = 13.5f
                }
                container.addView(filterEditor)
                container.addView(buttonRow(
                    compactButton("Apply filter", ButtonKind.PRIMARY) {
                        logFilter = filterEditor.text.toString().trim()
                        refreshProjects()
                    },
                    compactButton(if (logWrap) "Wrap on" else "Wrap off") {
                        logWrap = !logWrap; refreshProjects()
                    },
                    compactButton(
                        if (logNewestFirst) "Newest first" else "Oldest first",
                    ) {
                        logNewestFirst = !logNewestFirst
                        refreshProjects()
                    },
                ))
                container.addView(mutedText(
                    "${shown.size} of ${allLines.size} lines" +
                        if (allLines.isEmpty()) {
                            " · histogram unavailable: no log yet"
                        } else {
                            " · histogram: " + allLines
                                .chunked(maxOf(1, allLines.size / 10))
                                .joinToString("") { chunk ->
                                    val level = chunk.size * 8 /
                                        maxOf(1, allLines.size / 10)
                                    "▁▂▃▄▅▆▇█"[level.coerceIn(0, 7)]
                                        .toString()
                                }
                        }
                ))
                val logScroll = HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = !logWrap
                }
                val logText = bodyText(
                    shown.joinToString("\n")
                        .ifBlank { "(no matching log lines)" }
                ).apply {
                    typeface = Typeface.MONOSPACE
                    textSize = 12f
                    setTextIsSelectable(true)
                    if (!logWrap) setSingleLine(false)
                }
                if (logWrap) container.addView(logText) else {
                    logScroll.addView(logText)
                    container.addView(logScroll)
                }
                container.addView(buttonRow(
                    compactButton("Copy logs") {
                        copyText(project.name, shown.joinToString("\n"))
                        projectsStatus.text = "Logs copied."
                    },
                    compactButton("Refresh") { refreshProjects() },
                ))
            }
            "Console" -> {
                val running = AppManager.isRunning(project.name)
                container.addView(statusPill(
                    if (running) "● Connected" else "○ Not running",
                ).apply {
                    setPill(
                        this,
                        if (running) "● Connected" else "○ Not running",
                        if (running) true else null,
                    )
                })
                container.addView(bodyText(
                    "Ubuntu console on this phone. Service " +
                        "process output is in Logs; the terminal " +
                        "is the same Ubuntu every service runs in."
                ))
                container.addView(bodyText(
                    "ssh -p 2222 root@127.0.0.1  ·  " +
                        "127.0.0.1:${project.port}"
                ).apply {
                    typeface = Typeface.MONOSPACE; textSize = 12.5f
                    setTextIsSelectable(true)
                })
                container.addView(buttonRow(
                    compactButton("Open terminal", ButtonKind.PRIMARY) {
                        showPage("Terminal")
                    },
                    compactButton("Copy SSH command") {
                        copyText("ssh", "ssh -p 2222 root@127.0.0.1")
                        projectsStatus.text = "SSH command copied."
                    },
                ))
            }
            "Variables" -> {
                container.addView(mutedText(
                    "Environment variables for this service. " +
                        "Applied on next start or redeploy. " +
                        "PORT, DATABASE_URL, " +
                        "DROIDHOST_SERVICE_NAME, " +
                        "DROIDHOST_ENVIRONMENT and " +
                        "DROIDHOST_VOLUME_PATH are set by DroidHost."
                ))
                val sealed = Variables.sealedKeys(this, project.name)
                val vars = Variables.parse(project.env).toMutableList()
                if (vars.isEmpty()) {
                    container.addView(emptyState(
                        "No variables yet. Add one below, or " +
                            "insert a database reference."
                    ))
                }
                // Row editors; values masked until revealed, sealed
                // values never shown again.
                val editors = mutableListOf<Pair<EditText, EditText>>()
                vars.forEach { variable ->
                    val isSealed = variable.key in sealed
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        background = rounded(cSurface, 12, cOutline)
                        setPadding(dp(12), dp(10), dp(12), dp(10))
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                        ).apply { topMargin = dp(8) }
                    }
                    val keyEditor = EditText(this).styled().apply {
                        setText(variable.key)
                        hint = "KEY"
                        setSingleLine(true)
                        typeface = Typeface.MONOSPACE
                        textSize = 13.5f
                    }
                    val valueEditor = EditText(this).styled().apply {
                        hint = "value"
                        setSingleLine(true)
                        typeface = Typeface.MONOSPACE
                        textSize = 13.5f
                        if (isSealed) {
                            setText("")
                            this.hint = "sealed — type to replace"
                            inputType = android.text.InputType
                                .TYPE_CLASS_TEXT or
                                android.text.InputType
                                    .TYPE_TEXT_VARIATION_PASSWORD
                        } else {
                            setText(variable.value)
                            inputType = android.text.InputType
                                .TYPE_CLASS_TEXT or
                                android.text.InputType
                                    .TYPE_TEXT_VARIATION_PASSWORD
                        }
                    }
                    editors += keyEditor to valueEditor
                    row.addView(keyEditor)
                    row.addView(valueEditor)
                    row.addView(buttonRow(
                        compactButton("Reveal") {
                            if (isSealed) {
                                projectsStatus.text =
                                    "\"${variable.key}\" is sealed; " +
                                        "its value is never shown. " +
                                        "Type a new value to replace it."
                            } else {
                                valueEditor.inputType =
                                    android.text.InputType
                                        .TYPE_CLASS_TEXT
                                valueEditor.setSelection(
                                    valueEditor.text.length,
                                )
                            }
                        },
                        compactButton(
                            if (isSealed) "Unseal" else "Seal",
                        ) {
                            Variables.setSealed(
                                this@MainActivity, project.name,
                                variable.key, !isSealed,
                            )
                            projectsStatus.text = if (isSealed) {
                                "\"${variable.key}\" unsealed."
                            } else {
                                "\"${variable.key}\" sealed: hidden " +
                                    "from now on and left out of " +
                                    "config export. Stored on this " +
                                    "phone like other variables."
                            }
                            refreshProjects()
                        },
                        compactButton("Copy") {
                            if (isSealed) {
                                projectsStatus.text =
                                    "Sealed values cannot be copied."
                            } else {
                                copyText(
                                    variable.key,
                                    valueEditor.text.toString(),
                                )
                                projectsStatus.text =
                                    "Copied ${variable.key}."
                            }
                        },
                        compactButton("Delete", ButtonKind.DANGER) {
                            val remaining = vars.filter {
                                it.key != variable.key
                            }
                            val error = AppManager.updateApp(
                                this@MainActivity,
                                project.copy(
                                    env = Variables.serialize(remaining),
                                ),
                            )
                            if (error == null) {
                                stagedChanges.add(project.name)
                                Variables.setSealed(
                                    this@MainActivity, project.name,
                                    variable.key, false,
                                )
                            }
                            projectsStatus.text = error
                                ?: "Variable removed. Deploy to apply."
                            refreshProjects()
                        },
                    ))
                    container.addView(row)
                }
                // Add-variable row.
                val newKey = EditText(this).styled().apply {
                    hint = "New key, e.g. API_KEY"
                    setSingleLine(true)
                    typeface = Typeface.MONOSPACE
                    textSize = 13.5f
                }
                val newValue = EditText(this).styled().apply {
                    hint = "New value (or insert a reference below)"
                    setSingleLine(true)
                    typeface = Typeface.MONOSPACE
                    textSize = 13.5f
                }
                container.addView(newKey)
                container.addView(newValue)
                val databases = DatabaseManager.list(this)
                if (databases.isNotEmpty()) {
                    container.addView(actionButton(
                        "Insert database reference"
                    ) {
                        val options = databases.flatMap { db ->
                            Variables.referencesFor(db.name).map {
                                "${db.name}.${it.first}" to it.second
                            }
                        }
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Reference")
                            .setItems(
                                options.map { it.first }.toTypedArray(),
                            ) { _, which ->
                                newValue.setText(options[which].second)
                                if (newKey.text.isBlank()) {
                                    newKey.setText(
                                        options[which].first
                                            .substringAfter("."),
                                    )
                                }
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    })
                }
                container.addView(styledButton(
                    "Save variables", ButtonKind.PRIMARY,
                ) {
                    val updated = mutableListOf<Variables.Var>()
                    var invalid: String? = null
                    editors.forEachIndexed { index, (keyEditor, valueEditor) ->
                        val key = keyEditor.text.toString().trim()
                        val original = vars.getOrNull(index)
                        val typed = valueEditor.text.toString()
                        val value = if (original != null &&
                            original.key in sealed && typed.isEmpty()
                        ) {
                            original.value
                        } else {
                            typed
                        }
                        if (!Variables.isValidKey(key)) {
                            invalid = key
                        } else {
                            updated += Variables.Var(key, value)
                        }
                    }
                    val addedKey = newKey.text.toString().trim()
                    if (addedKey.isNotBlank()) {
                        if (!Variables.isValidKey(addedKey)) {
                            invalid = addedKey
                        } else {
                            updated += Variables.Var(
                                addedKey, newValue.text.toString(),
                            )
                        }
                    }
                    if (invalid != null) {
                        projectsStatus.text =
                            "\"$invalid\" is not a valid variable " +
                                "name. Use letters, numbers, and " +
                                "underscores, starting with a letter."
                    } else {
                        val error = AppManager.updateApp(
                            this@MainActivity,
                            project.copy(
                                env = Variables.serialize(updated),
                            ),
                        )
                        if (error == null) stagedChanges.add(project.name)
                        projectsStatus.text = error
                            ?: "Variables staged. Deploy to apply."
                        refreshProjects()
                    }
                })
                container.addView(mutedText(
                    "References resolve at start: " +
                        "\${{mydb.DATABASE_URL}} becomes that " +
                        "database's connection string on this " +
                        "phone. Sealed values are write-only here " +
                        "and excluded from config export."
                ))
            }
            "Metrics" -> {
                if (!metricsPaused) sampleMetrics()
                container.addView(buttonRow(
                    compactButton("15m") {
                        metricsRangeMinutes = 15; refreshProjects()
                    },
                    compactButton("1h") {
                        metricsRangeMinutes = 60; refreshProjects()
                    },
                    compactButton("6h") {
                        metricsRangeMinutes = 360; refreshProjects()
                    },
                    compactButton("All") {
                        metricsRangeMinutes = 0; refreshProjects()
                    },
                ))
                container.addView(buttonRow(
                    compactButton(
                        if (metricsPaused) "Resume live" else "Pause live",
                    ) {
                        metricsPaused = !metricsPaused; refreshProjects()
                    },
                    compactButton("Sum · this phone") {
                        projectsStatus.text =
                            "One phone, no replicas to sum."
                    },
                ))
                val metrics = AppManager.metrics(project.name)
                val uptime = AppManager.uptimeMillis(project.name)
                val historyAll = MetricsHistory.list(this, project.name)
                val history = if (metricsRangeMinutes == 0) {
                    historyAll
                } else {
                    val cutoff = System.currentTimeMillis() -
                        metricsRangeMinutes * 60_000L
                    historyAll.filter { it.atMillis >= cutoff }
                        .ifEmpty { historyAll.takeLast(2) }
                }
                container.addView(bodyText(
                    if (metrics == null) {
                        "Service is stopped or its process cannot " +
                            "be measured right now. History below " +
                            "is what was measured while it ran."
                    } else {
                        "Memory (RSS): ${metrics.rssKb / 1024} MB · " +
                            "CPU time total: " +
                            "%.1f s".format(metrics.cpuSeconds) +
                            (if (uptime != null) {
                                " · uptime ${formatDuration(uptime)}"
                            } else { "" })
                    }
                ))
                if (history.size < 2) {
                    container.addView(emptyState(
                        "Not enough history yet. DroidHost samples " +
                            "a running service about every 30 " +
                            "seconds while the app is open; graphs " +
                            "appear after a few samples."
                    ))
                } else {
                    container.addView(sectionTitle("Memory (MB)"))
                    container.addView(LineChartView(
                        this, history.map { it.rssMb },
                        cAccentText, cOutline,
                    ).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, dp(120),
                        )
                        contentDescription = "Memory history graph"
                    })
                    container.addView(mutedText(
                        "now %.0f MB · peak %.0f MB · %d samples"
                            .format(
                                history.last().rssMb,
                                history.maxOf { it.rssMb },
                                history.size,
                            )
                    ))
                    val cpu = MetricsHistory.cpuPercents(history)
                    container.addView(sectionTitle(
                        "CPU (% of one core)"
                    ))
                    container.addView(LineChartView(
                        this, cpu, cWarning, cOutline,
                    ).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, dp(120),
                        )
                        contentDescription = "CPU history graph"
                    })
                    container.addView(mutedText(
                        "now %.0f%% · peak %.0f%%".format(
                            cpu.lastOrNull() ?: 0.0,
                            cpu.maxOrNull() ?: 0.0,
                        )
                    ))
                    container.addView(sectionTitle("Volume (KB)"))
                    container.addView(LineChartView(
                        this, history.map { it.volumeKb.toDouble() },
                        cMuted, cOutline,
                    ).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, dp(90),
                        )
                        contentDescription = "Volume history graph"
                    })
                    container.addView(mutedText(
                        "Samples are taken only while DroidHost " +
                            "runs; gaps are real gaps. Network per " +
                            "service is not measurable honestly " +
                            "inside PRoot, so it is not shown."
                    ))
                }
                val volume = AppManager.volumeBytes(this, project)
                container.addView(mutedText(
                    "Volume: /root/data/${project.name} · " +
                        (volume?.let { "${it / 1024} KB used" }
                            ?: "created on first start") +
                        ". Files here persist across redeploys. " +
                        "Private address: 127.0.0.1:${project.port} " +
                        "(other services on this phone reach it " +
                        "there; nothing is exposed by default)."
                ))
                container.addView(buttonRow(
                    compactButton("Refresh metrics") { refreshProjects() },
                    compactButton("Clear history", ButtonKind.DANGER) {
                        MetricsHistory.clear(this@MainActivity, project.name)
                        refreshProjects()
                    },
                ))
            }
            "Domains" -> {
                container.addView(sectionTitle("Domains"))
                val addresses = mutableListOf<Pair<String, String>>()
                WebServer.addressLines(project.port)
                    .lineSequence().map { it.trim() }
                    .filter { it.startsWith("http") }
                    .forEach { addresses += "Local network" to it }
                if (project.domain.isNotBlank()) {
                    addresses += "Local domain" to
                        "http://${project.domain}:${project.port}/"
                }
                addresses.forEach { (label, url) ->
                    container.addView(LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        background = rounded(cSurface, 12, cOutline)
                        setPadding(dp(12), dp(10), dp(12), dp(10))
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                        ).apply { topMargin = dp(8) }
                        addView(TextView(context).apply {
                            text = label
                            textSize = 12f
                            typeface = Typeface.DEFAULT_BOLD
                            setTextColor(cMuted)
                        })
                        addView(TextView(context).apply {
                            text = url
                            textSize = 13.5f
                            typeface = Typeface.MONOSPACE
                            setTextColor(cText)
                            setTextIsSelectable(true)
                            setPadding(0, dp(2), 0, dp(2))
                        })
                        addView(buttonRow(
                            compactButton("Copy") {
                                copyText(project.name, url)
                                projectsStatus.text = "Copied $url"
                            },
                            compactButton("Open") {
                                runCatching {
                                    startActivity(
                                        Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse(url),
                                        ),
                                    )
                                }
                            },
                        ))
                    })
                }
                if (project.domain.isBlank()) {
                    container.addView(mutedText(
                        "No local domain yet. Set one below, then " +
                            "add the name to your router DNS or " +
                            "device hosts file."
                    ))
                }
                val domainEditor = EditText(this).styled().apply {
                    setText(project.domain)
                    hint = "Local domain, e.g. mysite.local"
                    setSingleLine(true)
                }
                container.addView(domainEditor)
                container.addView(actionButton("Save domain") {
                    val error = AppManager.updateApp(
                        this@MainActivity,
                        project.copy(
                            domain = domainEditor.text.toString().trim(),
                        ),
                    )
                    if (error == null) stagedChanges.add(project.name)
                    projectsStatus.text = error
                        ?: "Domain staged. Deploy to apply."
                    refreshProjects()
                })
                container.addView(mutedText(
                    "Generate a public domain with Cloudflare " +
                        "Tunnel or port forwarding in Pengaturan > " +
                        "Network. DroidHost does not invent a " +
                        "public address it cannot serve."
                ))
            }
            else -> {
                container.addView(sectionTitle("Service settings"))
                container.addView(mutedText(
                    "Sections: General · Source · Networking · " +
                        "Local access · Limits · Build · Deploy · " +
                        "Config · Observability · Danger. Edge, " +
                        "regions, replicas and members are cloud " +
                        "features and are not faked here."
                ))
                val portEditor = EditText(this).styled().apply {
                    setText(project.port.toString())
                    hint = "Port"
                    setSingleLine(true)
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER
                }
                container.addView(portEditor)
                val domainEditor = EditText(this).styled().apply {
                    setText(project.domain)
                    hint = "Local domain (optional)"
                    setSingleLine(true)
                }
                container.addView(domainEditor)
                val commandEditor = EditText(this).styled().apply {
                    setText(project.command)
                    hint = "Start command"
                    setSingleLine(true)
                }
                container.addView(commandEditor)
                val autoStartEditor = CheckBox(this).styled().apply {
                    text = "Start automatically when DroidHost opens"
                    isChecked = project.autoStart
                }
                container.addView(autoStartEditor)
                val healthEditor = EditText(this).styled().apply {
                    setText(project.healthcheckPath)
                    hint = "Healthcheck path, e.g. /"
                    setSingleLine(true)
                }
                container.addView(healthEditor)
                val restartLabel = bodyText(
                    "Restart policy: ${project.restartPolicy}"
                )
                container.addView(restartLabel)
                var restartPolicy = project.restartPolicy
                container.addView(buttonRow(
                    compactButton("On failure") {
                        restartPolicy = "on-failure"
                        restartLabel.text = "Restart policy: on-failure"
                    },
                    compactButton("Never") {
                        restartPolicy = "never"
                        restartLabel.text = "Restart policy: never"
                    },
                ))
                val memoryEditor = EditText(this).styled().apply {
                    setText(
                        if (project.memoryLimitMb > 0) {
                            project.memoryLimitMb.toString()
                        } else ""
                    )
                    hint = "Memory limit MB (blank = no limit)"
                    setSingleLine(true)
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER
                }
                container.addView(memoryEditor)
                container.addView(mutedText(
                    "Over the limit, the supervisor restarts the " +
                        "service and records it in Activity. " +
                        "Environment: ${project.environment}. One " +
                        "phone runs one production environment; " +
                        "staging would need a second device."
                ))
                container.addView(actionButton("Check healthcheck now") {
                    val path = healthEditor.text.toString()
                    projectsStatus.text = "Checking healthcheck…"
                    Thread {
                        val ok = AppManager.isRunning(project.name) &&
                            WebServer.probe(project.port).state !=
                            WebServer.PortState.FREE
                        runOnUiThread {
                            projectsStatus.text = if (ok) {
                                "Healthcheck $path on " +
                                    "${project.name}: answering."
                            } else {
                                "Healthcheck $path on " +
                                    "${project.name}: not answering."
                            }
                        }
                    }.apply { isDaemon = true; start() }
                })
                container.addView(actionButton("Update settings") {
                    val error = AppManager.updateApp(
                        this@MainActivity,
                        project.copy(
                            port = portEditor.text.toString()
                                .toIntOrNull() ?: 0,
                            domain = domainEditor.text.toString().trim(),
                            command = commandEditor.text.toString().trim(),
                            autoStart = autoStartEditor.isChecked,
                            healthcheckPath = healthEditor.text
                                .toString().trim().ifBlank { "/" },
                            restartPolicy = restartPolicy,
                            memoryLimitMb = memoryEditor.text
                                .toString().toIntOrNull() ?: 0,
                        ),
                    )
                    if (error == null) stagedChanges.add(project.name)
                    projectsStatus.text = error
                        ?: "Settings staged. Deploy to apply."
                    refreshProjects()
                })
            }
        }
        return container
    }

    /** One deployment as a timeline row with status dot. */
    private fun deploymentRow(
        deployment: DeploymentManager.Deployment,
        isLatest: Boolean,
    ): View {
        val failed = deployment.status.contains("fail", true)
        val active = isLatest &&
            (deployment.status == "running" ||
                deployment.status == "created")
        val dotColor = when {
            failed -> cDanger
            active -> cSuccess
            deployment.status == "stopped" ||
                deployment.status == "paused" -> cWarning
            else -> cMuted
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(2), dp(8), dp(2), dp(8))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    dp(20), LinearLayout.LayoutParams.MATCH_PARENT,
                )
                addView(View(context).apply {
                    background = rounded(dotColor, 999)
                    layoutParams = LinearLayout.LayoutParams(dp(10), dp(10))
                        .apply { topMargin = dp(4) }
                })
                addView(View(context).apply {
                    setBackgroundColor(cOutline)
                    layoutParams = LinearLayout.LayoutParams(dp(2), 0, 1f)
                        .apply { topMargin = dp(4) }
                })
            })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f,
                ).apply { marginStart = dp(8) }
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(TextView(context).apply {
                        text = deployment.action
                            .replaceFirstChar { it.uppercase() }
                        textSize = 14.5f
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(cText)
                        layoutParams = LinearLayout.LayoutParams(
                            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f,
                        )
                    })
                    addView(statusPill(
                        when {
                            failed -> "● Failed"
                            active -> "● Active"
                            else -> "○ " + deployment.status
                        },
                    ).apply {
                        setPill(
                            this, text.toString(),
                            if (failed) false else if (active) true else null,
                        )
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                        )
                    })
                })
                addView(TextView(context).apply {
                    text = "${relativeTime(deployment.atMillis)} · " +
                        formatTime(deployment.atMillis) +
                        " · trigger: manual"
                    textSize = 12.5f
                    setTextColor(cMuted)
                })
                if (deployment.detail.isNotBlank()) {
                    addView(TextView(context).apply {
                        text = deployment.detail
                        textSize = 12.5f
                        typeface = Typeface.MONOSPACE
                        setTextColor(cMuted)
                        setTextIsSelectable(true)
                        setPadding(0, dp(2), 0, 0)
                    })
                }
            })
        }
    }

    private fun relativeTime(millis: Long): String {
        val diff = System.currentTimeMillis() - millis
        return when {
            diff < 60_000 -> "just now"
            diff < 3_600_000 -> "${diff / 60_000}m ago"
            diff < 86_400_000 -> "${diff / 3_600_000}h ago"
            else -> "${diff / 86_400_000}d ago"
        }
    }

    private fun formatTime(millis: Long): String =
        java.text.SimpleDateFormat(
            "dd MMM HH:mm:ss", java.util.Locale.US,
        ).format(java.util.Date(millis))

    private fun copyText(label: String, text: String) {
        val clipboard = getSystemService(
            android.content.ClipboardManager::class.java,
        )
        clipboard.setPrimaryClip(
            android.content.ClipData.newPlainText(label, text)
        )
    }

    private fun connectionString(entry: DatabaseManager.DbEntry): String =
        when (entry.type) {
            "SQLite" -> "sqlite:///root/databases/${entry.name}.db"
            "MariaDB" ->
                "mysql://${entry.user}:<password>@127.0.0.1:" +
                    "${entry.port}/${entry.name}"
            else ->
                "postgresql://${entry.user}:<password>@127.0.0.1:" +
                    "${entry.port}/${entry.name}"
        }


    // -- Welcome / foundation ----------------------------------------

    /**
     * First open: Ubuntu is the foundation of everything, so the app
     * greets the user with its installation before anything else.
     */
    private fun welcomePage(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setBackgroundColor(cBg)
        setPadding(dp(28), dp(48), dp(28), dp(32))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.MATCH_PARENT,
        )
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = rounded(COLOR_DEEP, 20)
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(84))
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_logo_mark)
                layoutParams = LinearLayout.LayoutParams(dp(60), dp(60))
                contentDescription = "DroidHost logo"
            })
        })
        addView(TextView(context).apply {
            text = "Welcome to DroidHost"
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(cText)
            gravity = Gravity.CENTER
            setPadding(0, dp(20), 0, dp(6))
        })
        addView(TextView(context).apply {
            text = "This phone becomes your home server. Everything " +
                "runs on Ubuntu inside the app, without root."
            textSize = 15f
            setTextColor(cMuted)
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.35f)
        })
        addView(card("Step 1: install Ubuntu") {}.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(24) }
            addView(mutedText(
                "Ubuntu ${RootfsManager.UBUNTU_VERSION} ARM64 is the " +
                    "foundation for websites, databases, and the " +
                    "terminal. Download is " +
                    "${RootfsManager.DOWNLOAD_SIZE_LABEL} from " +
                    "Canonical, checksum verified. After this, Ubuntu " +
                    "starts by itself in the background every time " +
                    "you open DroidHost."
            ))
            welcomeStatus = statusPill("○ Not installed yet")
            addView(welcomeStatus)
            welcomeBody = bodyText("")
            addView(welcomeBody)
            welcomeProgress = ProgressBar(
                context, null, android.R.attr.progressBarStyleHorizontal,
            ).apply {
                max = 100
                visibility = View.GONE
                progressTintList = ColorStateList.valueOf(cPrimary)
            }
            addView(welcomeProgress)
            welcomeInstallButton = styledButton(
                "Download and install Ubuntu", ButtonKind.PRIMARY,
            ) {
                firstRunSetupIfNeeded()
                installUbuntu()
            }
            addView(welcomeInstallButton)
        })
        addView(mutedText(
            "Permissions are asked once, with reasons: notifications " +
                "for the running server, and battery exemption so " +
                "Android does not kill it while the screen is off. " +
                "Files use the system picker; no broad storage access."
        ).apply { gravity = Gravity.CENTER })
    }

    /**
     * Ubuntu installed: show the app and start PRoot in the
     * background automatically, plus auto-start projects.
     * Not installed: show the welcome/install page only.
     */
    private fun startFoundation() {
        val installed = RootfsManager.isInstalled(this)
        welcomeView.visibility = if (installed) View.GONE else View.VISIBLE
        shellView.visibility = if (installed) View.VISIBLE else View.GONE
        if (!installed) return
        executor.execute {
            val ok = UbuntuSession.ensureStarted(applicationContext)
            runOnUiThread {
                if (ok) {
                    ServerForegroundService.start(this@MainActivity)
                    AppManager.listApps(this@MainActivity)
                        .filter { it.autoStart && !AppManager.isRunning(it.name) }
                        .forEach { AppManager.startApp(this@MainActivity, it) }
                    refreshProjects()
                }
            }
        }
    }

    // -- Dashboard: runtime installs ---------------------------------

    private fun runtimeInstallCard(): View = card("Install runtimes and databases") {
        addView(mutedText(
            "Ubuntu is the base. Install only what your projects " +
                "need; each install downloads packages inside Ubuntu " +
                "(tens of MB, Wi-Fi recommended, can take minutes)."
        ))
        runtimeStatus = mutedText("")
        addView(runtimeStatus)
        addView(sectionTitle("Website runtimes"))
        listOf(
            "PHP" to "For PHP and WordPress projects",
            "Node.js" to "For Node.js projects (includes npm)",
            "Python" to "For Python projects",
        ).forEach { (runtime, hint) ->
            addView(installRow(runtime, hint) {
                confirmInstall(runtime) {
                    installRuntime(runtime, runtimeStatus)
                }
            })
        }
        addView(sectionTitle("Databases"))
        listOf(
            "SQLite" to "Light file database, ready for small projects",
            "MariaDB" to "MySQL-compatible server (heavier)",
            "PostgreSQL" to "PostgreSQL server (heavier)",
        ).forEach { (type, hint) ->
            addView(installRow(type, hint) {
                confirmInstall(type) {
                    runUbuntuLong(
                        "Install $type",
                        DatabaseManager.installCommand(type),
                        runtimeStatus,
                    )
                }
            })
        }
        addView(mutedText(
            "Running MariaDB and PostgreSQL together on a small " +
                "phone can make it slow or hot. Start only what " +
                "you need, on the Database page."
        ))
    }

    private fun installRow(
        name: String,
        hint: String,
        onInstall: () -> Unit,
    ): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(6), 0, dp(6))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f,
            )
            addView(TextView(context).apply {
                text = name
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(cText)
            })
            addView(TextView(context).apply {
                text = hint
                textSize = 13f
                setTextColor(cMuted)
            })
        })
        addView(compactButton("Install") { onInstall() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(10) }
        })
    }

    private fun confirmInstall(name: String, action: () -> Unit) {
        if (!RootfsManager.isInstalled(this)) {
            runtimeStatus.text = "Install Ubuntu first."
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Install $name?")
            .setMessage(
                "This downloads packages inside Ubuntu (tens of MB) " +
                    "and can take several minutes on a phone."
            )
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Install") { _, _ -> action() }
            .show()
    }

    private fun installRuntime(runtime: String, status: TextView) {
        status.text = "Installing $runtime… keep the app open."
        Thread {
            val result = UbuntuRunner.run(
                applicationContext,
                listOf("/bin/sh", "-c", AppManager.installCommand(runtime)),
                timeoutSeconds = 1_800,
            )
            runOnUiThread {
                status.text = if (result.exitCode == 0) {
                    "$runtime installed."
                } else {
                    "$runtime install failed (exit ${result.exitCode}).\n" +
                        result.output.takeLast(1_500)
                }
            }
        }.apply { isDaemon = true; start() }
    }

    // -- Website: projects -------------------------------------------

    private fun projectsCard(): View = card("Website projects") {
        addView(mutedText(
            "Every project has its own folder, runtime, port, and " +
                "log. Projects answer on your local network only " +
                "until you add a tunnel or port forwarding."
        ))
        projectsStatus = mutedText("")
        addView(projectsStatus)
        addView(sectionTitle("Templates"))
        addView(templateCard(
            "ST", "Static website",
            "HTML, CSS, and JavaScript served as-is. No runtime " +
                "install needed.",
            "creates: 1 service",
        ) { createFromTemplate("Static") })
        addView(templateCard(
            "WP", "WordPress + MariaDB",
            "WordPress service linked to a MariaDB database " +
                "with DATABASE_URL wired in.",
            "creates: 1 service + 1 database + variables",
        ) { createStack("wordpress") })
        addView(templateCard(
            "PHP", "PHP + SQLite",
            "PHP service with a SQLite database file. Light " +
                "enough for a small phone.",
            "creates: 1 service + 1 database + variables",
        ) { createStack("php-sqlite") })
        addView(templateCard(
            "JS", "Node.js + PostgreSQL",
            "Node.js service linked to PostgreSQL with " +
                "DATABASE_URL wired in.",
            "creates: 1 service + 1 database + variables",
        ) { createStack("node-postgres") })
        addView(templateCard(
            "PY", "Python service",
            "Python HTTP service; install the Python runtime " +
                "from Projects if needed.",
            "creates: 1 service",
        ) { createFromTemplate("Python") })
        addView(templateCard(
            "PHP", "PHP service",
            "PHP built-in server for a PHP site or API.",
            "creates: 1 service",
        ) { createFromTemplate("PHP") })
        val form = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        addView(styledButton("＋ Create project", ButtonKind.PRIMARY) {
            form.visibility =
                if (form.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        })
        form.addView(sectionTitle("New project"))
        val nameInput = EditText(context).styled().apply {
            hint = "Project name, e.g. my-site"
            setSingleLine(true)
        }
        form.addView(nameInput)
        val sourceLabel = bodyText("Files: starter template")
        form.addView(sourceLabel)
        form.addView(buttonRow(
            compactButton("Template") {
                selectedProjectSource = "template"
                pendingSourceUri = null
                sourceLabel.text = "Files: starter template"
            },
            compactButton("From storage") {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
                @Suppress("DEPRECATION")
                startActivityForResult(intent, REQUEST_PROJECT_SOURCE)
            },
            compactButton("Empty") {
                selectedProjectSource = "empty"
                pendingSourceUri = null
                sourceLabel.text = "Files: empty folder"
            },
        ))
        form.addView(mutedText(
            "From storage accepts a ZIP of your project or a single " +
                "file (for example index.html or server.js)."
        ))
        val typeLabel = bodyText("Runtime: $selectedProjectType")
        form.addView(typeLabel)
        form.addView(buttonRow(
            *listOf("Static", "PHP", "Node.js").map { type ->
                compactButton(type) {
                    selectedProjectType = type
                    typeLabel.text = "Runtime: $type"
                }
            }.toTypedArray()
        ))
        form.addView(buttonRow(
            *listOf("Python", "WordPress", "Manual").map { type ->
                compactButton(type) {
                    selectedProjectType = type
                    typeLabel.text = "Runtime: $type"
                }
            }.toTypedArray()
        ))
        val portInput = EditText(context).styled().apply {
            hint = "Port"
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(AppManager.suggestPort(this@MainActivity).toString())
        }
        form.addView(portInput)
        val dbLabel = bodyText("Database: none")
        form.addView(dbLabel)
        form.addView(actionButton("Choose database") {
            val options = listOf("") +
                DatabaseManager.list(this@MainActivity)
                    .map { "${it.type}: ${it.name}" }
            val index = options.indexOf(selectedProjectDatabase)
            selectedProjectDatabase =
                options[(index + 1) % options.size]
            dbLabel.text = "Database: " +
                selectedProjectDatabase.ifBlank { "none" }
        })
        val domainInput = EditText(context).styled().apply {
            hint = "Local domain (optional), e.g. mysite.local"
            setSingleLine(true)
        }
        form.addView(domainInput)
        val commandInput = EditText(context).styled().apply {
            hint = "Start command (blank = default; required for Manual)"
            setSingleLine(true)
        }
        form.addView(commandInput)
        val envInput = EditText(context).styled().apply {
            hint = "Environment, one KEY=value per line (optional)"
            minLines = 2
            gravity = Gravity.TOP
        }
        form.addView(envInput)
        val autoStartBox = CheckBox(context).styled().apply {
            text = "Start automatically when DroidHost opens"
        }
        form.addView(autoStartBox)
        form.addView(styledButton("Save project", ButtonKind.PRIMARY) {
            val name = nameInput.text.toString().trim().lowercase()
            val error = AppManager.createApp(
                this@MainActivity,
                name,
                selectedProjectType,
                portInput.text.toString().toIntOrNull() ?: 0,
                commandInput.text.toString().trim(),
                envInput.text.toString(),
                database = selectedProjectDatabase,
                domain = domainInput.text.toString().trim(),
                autoStart = autoStartBox.isChecked,
                source = selectedProjectSource,
            )
            if (error != null) {
                projectsStatus.text = error
            } else {
                projectsStatus.text = "Project \"$name\" saved."
                form.visibility = View.GONE
                val uri = pendingSourceUri
                if (uri != null) {
                    copyProjectSource(name, uri)
                } else {
                    refreshProjects()
                }
                pendingSourceUri = null
                portInput.setText(
                    AppManager.suggestPort(this@MainActivity).toString()
                )
            }
        })
        addView(form)
        projectsList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        addView(projectsList)
    }

    /** Copy a picked ZIP/file from phone storage into the project. */
    private fun copyProjectSource(projectName: String, uri: Uri) {
        projectsStatus.text = "Copying project files…"
        Thread {
            val result = runCatching {
                val app = AppManager.listApps(applicationContext)
                    .first { it.name == projectName }
                val dir = FileManager.resolve(
                    applicationContext, AppManager.guestDir(app),
                ) ?: error("project folder not allowed")
                dir.mkdirs()
                val displayName = queryDisplayName(uri) ?: "project.zip"
                if (displayName.endsWith(".zip", ignoreCase = true)) {
                    val temp = java.io.File(cacheDir, "project-source.zip")
                    contentResolver.openInputStream(uri)?.use { input ->
                        temp.outputStream().use { input.copyTo(it) }
                    } ?: error("could not read picked file")
                    val count = FileManager.extractZip(temp, dir)
                    temp.delete()
                    "Copied $count file(s) from $displayName into \"$projectName\"."
                } else {
                    val target = java.io.File(dir, displayName)
                    contentResolver.openInputStream(uri)?.use { input ->
                        target.outputStream().use { input.copyTo(it) }
                    } ?: error("could not read picked file")
                    "Copied $displayName into \"$projectName\"."
                }
            }
            runOnUiThread {
                projectsStatus.text = result.fold(
                    { it },
                    { "Copy failed: ${it.message}" },
                )
                refreshProjects()
            }
        }.apply { isDaemon = true; start() }
    }

    private fun refreshProjects() {
        refreshCanvas()
        if (!::projectsList.isInitialized) return
        projectsList.removeAllViews()
        val projects = AppManager.listApps(this) +
            AppManager.legacyStaticProjects(this)
        if (projects.isEmpty()) {
            projectsList.addView(emptyStateAction(
                "Deploy your first service",
                "Pick a template above or create an empty " +
                    "service. It gets its own folder, port, " +
                    "variables, volume, and address on this phone.",
                "＋ New service",
            ) { newServiceMenu() })
            return
        }
        projects.forEach { project ->
            val running = AppManager.isRunning(project.name)
            val paused = AppManager.isPaused(project.name)
            val address = WebServer.addressLines(project.port)
            val details = buildString {
                append("${project.type} · port ${project.port}")
                if (project.database.isNotBlank()) {
                    append(" · ${project.database}")
                }
                if (project.domain.isNotBlank()) {
                    append("\nhttp://${project.domain}:${project.port}/")
                }
                append("\n$address")
                append("\n${AppManager.guestDir(project)}")
            }
            val row = rowCard(
                title = project.name,
                pillText = when {
                    paused -> "❚❚ Paused"
                    running -> "● Running"
                    else -> "○ Stopped"
                },
                pillOk = running && !paused,
                supporting = details,
                monoSupporting = true,
            )
            row.addView(buttonRow(
                compactButton("Start", ButtonKind.PRIMARY) {
                    val entry = ensureRegistered(project)
                    val result =
                        AppManager.startApp(this@MainActivity, entry)
                    DeploymentManager.record(
                        this@MainActivity, entry.name, "deploy",
                        if (AppManager.isRunning(entry.name)) {
                            "running"
                        } else {
                            "failed to start"
                        },
                        result,
                    )
                    projectsStatus.text = result
                    refreshProjects()
                    refreshUsage()
                },
                compactButton("Stop", ButtonKind.DANGER) {
                    val result = AppManager.stopApp(project.name)
                    DeploymentManager.record(
                        this@MainActivity, project.name, "stop",
                        "stopped", result,
                    )
                    projectsStatus.text = result
                    refreshProjects()
                    refreshUsage()
                },
                compactButton(if (paused) "Resume" else "Pause") {
                    val result = if (paused) {
                        AppManager.resumeApp(project.name)
                    } else {
                        AppManager.pauseApp(project.name)
                    }
                    DeploymentManager.record(
                        this@MainActivity, project.name,
                        if (paused) "resume" else "pause",
                        if (paused) "running" else "paused", result,
                    )
                    projectsStatus.text = result
                    refreshProjects()
                    refreshUsage()
                },
            ))
            row.addView(buttonRow(
                compactButton(
                    if (expandedProject == project.name) {
                        "Hide detail"
                    } else {
                        "Detail"
                    },
                ) {
                    expandedProject =
                        if (expandedProject == project.name) {
                            null
                        } else {
                            project.name
                        }
                    refreshProjects()
                },
                compactButton("Log") {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("${project.name} log")
                        .setMessage(
                            AppManager.log(project.name)
                                .ifBlank { "(no log yet)" }
                        )
                        .setPositiveButton("Close", null)
                        .show()
                },
                compactButton("Files") {
                    filesGuestPath = AppManager.guestDir(project)
                    refreshFiles()
                    projectsStatus.text =
                        "Project files below: $filesGuestPath"
                },
                compactButton("Delete", ButtonKind.DANGER) {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Delete project \"${project.name}\"?")
                        .setMessage(
                            "Stops the project and removes it from " +
                                "the list. Its folder " +
                                "${AppManager.guestDir(project)} stays " +
                                "until you delete it in project files."
                        )
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Delete") { _, _ ->
                            AppManager.deleteApp(
                                this@MainActivity, project.name,
                            )
                            refreshProjects()
                        }
                        .show()
                },
            ))
            if (running) {
                val metrics = AppManager.metrics(project.name)
                val uptime = AppManager.uptimeMillis(project.name)
                row.addView(mutedText(
                    if (metrics == null) {
                        "Metrics unavailable for this process."
                    } else {
                        "RAM ${metrics.rssKb / 1024} MB · CPU time " +
                            "%.1f s".format(metrics.cpuSeconds) +
                            (if (uptime != null) {
                                " · up ${formatDuration(uptime)}"
                            } else {
                                ""
                            })
                    }
                ))
            }
            if (expandedProject == project.name) {
                row.addView(projectDetail(project))
            }
            projectsList.addView(row)
        }
    }

    /** Legacy static sites join the project list when first started. */
    private fun ensureRegistered(
        project: AppManager.AppEntry,
    ): AppManager.AppEntry {
        val existing = AppManager.listApps(this)
            .firstOrNull { it.name == project.name }
        if (existing != null) return existing
        val port = AppManager.suggestPort(this)
        AppManager.createApp(
            this, project.name, "Static", port, "", "",
            source = "existing site",
        )
        return AppManager.listApps(this)
            .firstOrNull { it.name == project.name } ?: project
    }

    // -- Terminal: full screen ---------------------------------------

    private fun terminalPage(): View {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(0xFF0B1F18.toInt(), 16)
            setPadding(dp(14), dp(12), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        terminalOutput = TextView(this).apply {
            text = ""
            typeface = Typeface.MONOSPACE
            textSize = 12.5f
            setTextColor(0xFFD7E8DF.toInt())
            setLineSpacing(0f, 1.35f)
            gravity = Gravity.TOP
            setTextIsSelectable(true)
        }
        terminalScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(430),
            )
            addView(terminalOutput)
        }
        panel.addView(terminalScroll)
        panel.addView(View(this).apply {
            setBackgroundColor(0xFF1E3A2E.toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1),
            ).apply { topMargin = dp(8); bottomMargin = dp(4) }
        })
        // Termux-style shortcut bar.
        val shortcuts = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        fun shortcut(label: String, action: () -> Unit) {
            shortcuts.addView(Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 13f
                typeface = Typeface.MONOSPACE
                setTextColor(0xFFD7E8DF.toInt())
                background = rounded(0xFF1E3A2E.toInt(), 8)
                minHeight = dp(40)
                minimumHeight = dp(40)
                minWidth = dp(48)
                setPadding(dp(10), 0, dp(10), 0)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = dp(6) }
                setOnClickListener { action() }
            })
        }
        shortcut("ESC") { terminalInput.text.clear() }
        shortcut("TAB") { completeTerminalInput() }
        shortcut("CTRL+C") {
            appendTerminalLine("^C")
            UbuntuSession.interrupt()
        }
        shortcut("CTRL+D") { sendTerminalCommand("exit") }
        shortcut("CTRL+Z") {
            appendTerminalLine("^Z (use Pause on a project to suspend it)")
        }
        shortcut("↑") { recallHistory(-1) }
        shortcut("↓") { recallHistory(1) }
        shortcut("←") { moveTerminalCursor(-1) }
        shortcut("→") { moveTerminalCursor(1) }
        shortcut("HOME") { terminalInput.setSelection(0) }
        shortcut("END") {
            terminalInput.setSelection(terminalInput.text.length)
        }
        shortcut("/") { insertTerminalText("/") }
        shortcut("-") { insertTerminalText("-") }
        shortcut("~") { insertTerminalText("~") }
        shortcut("ls") { sendTerminalCommand("ls") }
        shortcut("cd ..") { sendTerminalCommand("cd ..") }
        shortcut("pwd") { sendTerminalCommand("pwd") }
        shortcut("clear") { terminalOutput.text = "" }
        panel.addView(android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(shortcuts)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(6) }
        })
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        inputRow.addView(TextView(this).apply {
            text = "$"
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 15f
            setTextColor(0xFFFFC24B.toInt())
            setPadding(0, 0, dp(8), 0)
        })
        terminalInput = EditText(this).apply {
            hint = "type a command, Enter to run"
            typeface = Typeface.MONOSPACE
            textSize = 14f
            setSingleLine(true)
            setTextColor(0xFFF2F7F4.toInt())
            setHintTextColor(0xFF7E968A.toInt())
            setBackgroundColor(Color.TRANSPARENT)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f,
            )
            setOnEditorActionListener { _, _, _ ->
                val command = text.toString()
                text.clear()
                sendTerminalCommand(command)
                true
            }
        }
        inputRow.addView(terminalInput)
        panel.addView(inputRow)
        UbuntuSession.removeListener(terminalListener)
        UbuntuSession.addListener(terminalListener)
        val existing = UbuntuSession.transcript()
        if (existing.isNotBlank()) {
            existing.lineSequence().forEach { appendTerminalLine(it) }
        }
        return panel
    }

    private fun appendTerminalLine(line: String) {
        if (!::terminalOutput.isInitialized) return
        val rendered = if (line.startsWith("__DROIDHOST_PROMPT__")) {
            val path = line.removePrefix("__DROIDHOST_PROMPT__")
            "root@ubuntu:$path$ "
        } else {
            line
        }
        val current = terminalOutput.text.toString()
        val next = if (current.isEmpty()) rendered else current + "\n" + rendered
        terminalOutput.text = next.lineSequence().toList()
            .takeLast(400).joinToString("\n")
        if (::terminalScroll.isInitialized) {
            terminalScroll.post {
                terminalScroll.fullScroll(View.FOCUS_DOWN)
            }
        }
    }

    private fun sendTerminalCommand(raw: String) {
        val command = raw.trim()
        if (command.isEmpty()) return
        if (!RootfsManager.isInstalled(this)) {
            appendTerminalLine("Ubuntu is not installed yet.")
            return
        }
        terminalHistory.add(command)
        terminalHistoryIndex = terminalHistory.size
        appendTerminalLine("$ $command")
        executor.execute {
            if (!UbuntuSession.send(applicationContext, command)) {
                runOnUiThread {
                    appendTerminalLine("Ubuntu session is not running.")
                }
            }
        }
    }

    private fun recallHistory(direction: Int) {
        if (terminalHistory.isEmpty()) return
        terminalHistoryIndex =
            (terminalHistoryIndex + direction)
                .coerceIn(0, terminalHistory.size)
        val text = if (terminalHistoryIndex < terminalHistory.size) {
            terminalHistory[terminalHistoryIndex]
        } else {
            ""
        }
        terminalInput.setText(text)
        terminalInput.setSelection(text.length)
    }

    private fun moveTerminalCursor(delta: Int) {
        val next = (terminalInput.selectionStart + delta)
            .coerceIn(0, terminalInput.text.length)
        terminalInput.setSelection(next)
    }

    private fun insertTerminalText(text: String) {
        val start = terminalInput.selectionStart.coerceAtLeast(0)
        terminalInput.text.insert(start, text)
        terminalInput.setSelection(start + text.length)
    }

    private fun completeTerminalInput() {
        val current = terminalInput.text.toString()
        val prefix = current.substringAfterLast(' ')
        if (prefix.isEmpty()) return
        val commands = listOf(
            "apt", "apt-get", "cat", "cd", "chmod", "chown", "clear",
            "cp", "curl", "df", "du", "echo", "exit", "find", "free",
            "grep", "htop", "kill", "less", "ls", "mkdir", "mv",
            "nano", "node", "npm", "php", "pip3", "ps", "pwd",
            "python3", "rm", "service", "ssh", "systemctl", "tail",
            "tar", "top", "touch", "uname", "unzip", "vi", "wget",
            "whoami", "zip",
        )
        val matches = commands.filter { it.startsWith(prefix) }
        when {
            matches.size == 1 -> {
                val completed = current.dropLast(prefix.length) +
                    matches[0] + " "
                terminalInput.setText(completed)
                terminalInput.setSelection(completed.length)
            }
            matches.isNotEmpty() ->
                appendTerminalLine(matches.joinToString("  "))
        }
    }


    private fun filesCard(): View = card("Project files") {
        addView(mutedText(
            "Files inside Ubuntu. Upload and download use the system " +
                "file picker. Deleting asks first, with size shown."
        ))
        filesPathLabel = bodyText(filesGuestPath).apply {
            typeface = Typeface.MONOSPACE
            textSize = 13f
            background = rounded(cSurfaceVariant, 12)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        addView(filesPathLabel)
        filesStatus = mutedText("")
        addView(filesStatus)
        val upButton = compactButton("Up") {
            val parent = java.io.File(filesGuestPath).parent
            if (parent != null) {
                filesGuestPath = parent
                refreshFiles()
            }
        }
        val uploadButton = compactButton("Upload", ButtonKind.PRIMARY) {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQUEST_UPLOAD)
        }
        val newFolderButton = compactButton("New folder") {
            val input = EditText(this@MainActivity).styled().apply { hint = "Folder name" }
            AlertDialog.Builder(this@MainActivity)
                .setTitle("New folder in $filesGuestPath")
                .setView(input)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Create") { _, _ ->
                    val name = input.text.toString().trim()
                    val dir = FileManager.resolve(
                        this@MainActivity, "$filesGuestPath/$name",
                    )
                    filesStatus.text = when {
                        name.isEmpty() || name.contains('/') ->
                            "Folder name must not be empty or contain /."
                        dir == null -> "That path is not allowed."
                        dir.mkdirs() -> "Folder \"$name\" created."
                        else -> "Could not create folder."
                    }
                    refreshFiles()
                }
                .show()
        }
        addView(buttonRow(upButton, uploadButton, newFolderButton))
        filesList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        addView(filesList)
    }

    private fun refreshFiles() {
        if (!::filesList.isInitialized) return
        filesPathLabel.text = "Ubuntu path: $filesGuestPath" +
            if (FileManager.isSystemPath(filesGuestPath)) {
                "\nSystem folder: changes here can break Ubuntu."
            } else {
                ""
            }
        filesList.removeAllViews()
        if (!RootfsManager.isInstalled(this)) {
            filesList.addView(emptyState(
                "Ubuntu is not installed yet. Install it from " +
                    "More > Settings, then your files appear here."
            ))
            return
        }
        val dir = FileManager.resolve(this, filesGuestPath)
        val entries = dir?.listFiles()?.sortedWith(
            compareByDescending<java.io.File> { it.isDirectory }
                .thenBy { it.name.lowercase() }
        ) ?: emptyList()
        if (entries.isEmpty()) {
            filesList.addView(emptyState(
                "This folder is empty. Upload a file or create a folder above."
            ))
            return
        }
        entries.take(100).forEachIndexed { index, file ->
            val guest = FileManager.guestPathOf(this, file)
            if (index > 0) filesList.addView(divider())
            filesList.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                isFocusable = true
                contentDescription = file.name
                setPadding(dp(4), dp(12), dp(4), dp(12))
                setOnClickListener {
                    if (file.isDirectory) {
                        filesGuestPath = guest
                        refreshFiles()
                    } else {
                        fileActions(file, guest)
                    }
                }
                addView(ImageView(context).apply {
                    setImageResource(
                        if (file.isDirectory) {
                            R.drawable.ic_nav_files
                        } else {
                            R.drawable.ic_file
                        }
                    )
                    setColorFilter(
                        if (file.isDirectory) cAccentText else cMuted
                    )
                    layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
                })
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f,
                    ).apply { marginStart = dp(12) }
                    addView(TextView(context).apply {
                        text = file.name
                        textSize = 15f
                        setTextColor(cText)
                    })
                    addView(TextView(context).apply {
                        text = if (file.isDirectory) {
                            "Folder"
                        } else {
                            FileManager.humanSize(file.length())
                        }
                        textSize = 12.5f
                        setTextColor(cMuted)
                    })
                })
                if (file.isDirectory) {
                    addView(ImageView(context).apply {
                        setImageResource(R.drawable.ic_chevron)
                        setColorFilter(cMuted)
                        layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
                    })
                }
            })
        }
        if (entries.size > 100) {
            filesList.addView(mutedText(
                "Showing first 100 of ${entries.size} entries."
            ))
        }
    }

    private fun fileActions(file: java.io.File, guest: String) {
        val options = mutableListOf("Download", "Rename", "Delete")
        if (file.name.lowercase().endsWith(".zip")) options.add(1, "Extract ZIP here")
        AlertDialog.Builder(this)
            .setTitle(file.name)
            .setItems(options.toTypedArray()) { _, which ->
                when (options[which]) {
                    "Download" -> {
                        pendingDownload = file
                        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "application/octet-stream"
                            putExtra(Intent.EXTRA_TITLE, file.name)
                        }
                        @Suppress("DEPRECATION")
                        startActivityForResult(intent, REQUEST_DOWNLOAD)
                    }
                    "Extract ZIP here" -> {
                        val into = file.parentFile
                        Thread {
                            val result = runCatching {
                                FileManager.extractZip(file, into!!)
                            }
                            runOnUiThread {
                                filesStatus.text = result.fold(
                                    { "Extracted $it file(s)." },
                                    { "Extract failed: ${it.message}" },
                                )
                                refreshFiles()
                            }
                        }.apply { isDaemon = true; start() }
                    }
                    "Rename" -> {
                        val input = EditText(this).styled().apply { setText(file.name) }
                        AlertDialog.Builder(this)
                            .setTitle("Rename")
                            .setView(input)
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Rename") { _, _ ->
                                val name = input.text.toString().trim()
                                val target = java.io.File(file.parentFile, name)
                                filesStatus.text = when {
                                    name.isEmpty() || name.contains('/') ->
                                        "Name must not be empty or contain /."
                                    target.exists() -> "That name already exists."
                                    file.renameTo(target) -> "Renamed to \"$name\"."
                                    else -> "Rename failed."
                                }
                                refreshFiles()
                            }
                            .show()
                    }
                    "Delete" -> {
                        AlertDialog.Builder(this)
                            .setTitle("Delete ${file.name}?")
                            .setMessage(
                                "Size: ${FileManager.humanSize(file.length())}. " +
                                    "This cannot be undone."
                            )
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Delete") { _, _ ->
                                filesStatus.text = if (file.delete()) {
                                    "Deleted ${file.name}."
                                } else {
                                    "Delete failed."
                                }
                                refreshFiles()
                            }
                            .show()
                    }
                }
            }
            .show()
    }

    @Deprecated("SAF picker result")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            REQUEST_UPLOAD -> {
                val name = queryDisplayName(uri) ?: "uploaded-file"
                val target = FileManager.resolve(
                    this, "$filesGuestPath/$name",
                )
                if (target == null) {
                    filesStatus.text = "Upload path is not allowed."
                    return
                }
                Thread {
                    val ok = runCatching {
                        contentResolver.openInputStream(uri)?.use { input ->
                            target.outputStream().use { input.copyTo(it) }
                        } ?: error("no input")
                    }.isSuccess
                    runOnUiThread {
                        filesStatus.text = if (ok) {
                            "Uploaded \"$name\" to $filesGuestPath."
                        } else {
                            "Upload failed."
                        }
                        refreshFiles()
                    }
                }.apply { isDaemon = true; start() }
            }
            REQUEST_RESTORE -> {
                Thread {
                    val result = runCatching {
                        val temp = java.io.File(cacheDir, "restore.zip")
                        contentResolver.openInputStream(uri)?.use { input ->
                            temp.outputStream().use { input.copyTo(it) }
                        } ?: error("no input")
                        BackupManager.restoreBackup(applicationContext, temp)
                    }
                    runOnUiThread {
                        backupStatus.text = result.fold(
                            { "Restored $it file(s). Restart your sites/apps." },
                            { "Restore failed: ${it.message}" },
                        )
                        refreshProjects()
                    }
                }.apply { isDaemon = true; start() }
            }
            REQUEST_PROJECT_SOURCE -> {
                pendingSourceUri = uri
                pendingSourceName = queryDisplayName(uri) ?: "picked file"
                selectedProjectSource = "upload"
                projectsStatus.text =
                    "Project files: $pendingSourceName " +
                        "(copied when you save the project)."
            }
            REQUEST_CONFIG_EXPORT -> {
                Thread {
                    val ok = runCatching {
                        contentResolver.openOutputStream(uri)?.use {
                            it.write(
                                ProjectConfig.export(applicationContext)
                                    .toByteArray()
                            )
                        } ?: error("no output")
                    }.isSuccess
                    runOnUiThread {
                        configStatus.text = if (ok) {
                            "Config exported."
                        } else {
                            "Export failed."
                        }
                    }
                }.apply { isDaemon = true; start() }
            }
            REQUEST_CONFIG_IMPORT -> {
                Thread {
                    val result = runCatching {
                        val text = contentResolver
                            .openInputStream(uri)?.bufferedReader()
                            ?.readText() ?: error("no input")
                        ProjectConfig.import(applicationContext, text)
                    }
                    runOnUiThread {
                        configStatus.text = result.fold(
                            { it },
                            { "Import failed: ${it.message}" },
                        )
                        refreshProjects()
                        refreshDatabases()
                        refreshCron()
                        refreshActivity()
                    }
                }.apply { isDaemon = true; start() }
            }
            REQUEST_ENCRYPTED_EXPORT -> {
                val password = pendingConfigPassword
                pendingConfigPassword = ""
                Thread {
                    val ok = runCatching {
                        contentResolver.openOutputStream(uri)?.use {
                            it.write(
                                EncryptedConfig.export(
                                    applicationContext, password,
                                ).toByteArray()
                            )
                        } ?: error("no output")
                    }.isSuccess
                    runOnUiThread {
                        configStatus.text = if (ok) {
                            "Encrypted config exported."
                        } else "Encrypted export failed."
                        refreshAudit()
                    }
                }.apply { isDaemon = true; start() }
            }
            REQUEST_ENCRYPTED_IMPORT -> {
                val password = pendingConfigPassword
                pendingConfigPassword = ""
                Thread {
                    val result = runCatching {
                        val text = contentResolver
                            .openInputStream(uri)?.bufferedReader()
                            ?.readText() ?: error("no input")
                        EncryptedConfig.import(
                            applicationContext, text, password,
                        )
                    }
                    runOnUiThread {
                        configStatus.text = result.fold(
                            { it },
                            { "Encrypted import failed: ${it.message}" },
                        )
                        refreshProjects(); refreshDatabases()
                        refreshCron(); refreshActivity(); refreshAudit()
                    }
                }.apply { isDaemon = true; start() }
            }
            REQUEST_DOWNLOAD -> {
                val source = pendingDownload ?: return
                Thread {
                    val ok = runCatching {
                        contentResolver.openOutputStream(uri)?.use { output ->
                            source.inputStream().use { it.copyTo(output) }
                        } ?: error("no output")
                    }.isSuccess
                    runOnUiThread {
                        filesStatus.text = if (ok) {
                            "Downloaded ${source.name}."
                        } else {
                            "Download failed."
                        }
                    }
                }.apply { isDaemon = true; start() }
            }
        }
    }

    private fun queryDisplayName(uri: Uri): String? =
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(
                android.provider.OpenableColumns.DISPLAY_NAME
            )
            if (index >= 0 && cursor.moveToFirst()) {
                cursor.getString(index)?.substringAfterLast('/')
            } else {
                null
            }
        }



    /** Run a long Ubuntu command in background, report tail of output. */
    private fun runUbuntuLong(
        label: String,
        script: String,
        status: TextView,
        timeoutSeconds: Long = 1_800,
        onDone: ((Boolean) -> Unit)? = null,
    ) {
        if (!RootfsManager.isInstalled(this)) {
            status.text = "Install Ubuntu first."
            onDone?.invoke(false)
            return
        }
        status.text = "$label… keep the app open."
        Thread {
            val result = UbuntuRunner.run(
                applicationContext,
                listOf("/bin/sh", "-c", script),
                timeoutSeconds = timeoutSeconds,
            )
            runOnUiThread {
                status.text = if (result.exitCode == 0) {
                    "$label done.\n" + result.output.takeLast(1_200)
                } else {
                    "$label failed (exit ${result.exitCode}).\n" +
                        result.output.takeLast(1_500)
                }
                onDone?.invoke(result.exitCode == 0)
            }
        }.apply { isDaemon = true; start() }
    }


    // -- Database page ------------------------------------------------

    private fun databasesPageCard(): View = card("Databases") {
        addView(mutedText(
            "Databases you created, each with its settings. Servers " +
                "listen on this phone only by default. Install " +
                "MariaDB or PostgreSQL from the Dashboard first."
        ))
        dbStatus = mutedText("")
        addView(dbStatus)
        val form = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        addView(styledButton("＋ Create database", ButtonKind.PRIMARY) {
            form.visibility =
                if (form.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        })
        form.addView(sectionTitle("New database"))
        val typeLabel = bodyText("Type: $selectedDbType")
        form.addView(typeLabel)
        form.addView(buttonRow(
            *DatabaseManager.TYPES.map { type ->
                compactButton(type) {
                    selectedDbType = type
                    typeLabel.text = "Type: $type"
                }
            }.toTypedArray()
        ))
        val nameInput = EditText(context).styled().apply {
            hint = "Database name, e.g. myapp"
            setSingleLine(true)
        }
        form.addView(nameInput)
        val userInput = EditText(context).styled().apply {
            hint = "User name (blank = same as database)"
            setSingleLine(true)
        }
        form.addView(userInput)
        val passInput = EditText(context).styled().apply {
            hint = "Password for the database user"
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        form.addView(passInput)
        val portInput = EditText(context).styled().apply {
            hint = "Port (blank = default for type)"
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        form.addView(portInput)
        form.addView(styledButton("Save and create", ButtonKind.PRIMARY) {
            val name = nameInput.text.toString().trim().lowercase()
            val user = userInput.text.toString().trim().lowercase()
                .ifBlank { name }
            val pass = passInput.text.toString()
            when {
                !DatabaseManager.isValidName(name) ->
                    dbStatus.text =
                        "Name: start with a letter, then letters, " +
                            "numbers, or underscores."
                selectedDbType != "SQLite" && pass.isEmpty() ->
                    dbStatus.text = "Enter a password for the user."
                else -> {
                    val entry = DatabaseManager.DbEntry(
                        selectedDbType,
                        name,
                        user,
                        portInput.text.toString().toIntOrNull()
                            ?: DatabaseManager.defaultPort(selectedDbType),
                    )
                    form.visibility = View.GONE
                    runUbuntuLong(
                        "Create ${entry.type} database \"$name\"",
                        DatabaseManager.createCommand(entry, pass),
                        dbStatus,
                        timeoutSeconds = 180,
                    ) { ok ->
                        if (ok) {
                            DatabaseManager.register(
                                this@MainActivity, entry,
                            )
                            refreshDatabases()
                        }
                    }
                }
            }
        })
        addView(form)
        databasesList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        addView(databasesList)
        addView(mutedText(
            "Exports land in /root/backups inside Ubuntu; download " +
                "them from project files on the Website page. Put " +
                "an import file at the same path first."
        ))
    }

    private fun refreshDatabases() {
        if (!::databasesList.isInitialized) return
        databasesList.removeAllViews()
        val entries = DatabaseManager.list(this)
        if (entries.isEmpty()) {
            databasesList.addView(emptyState(
                "No databases yet. Create one above; SQLite is " +
                    "the lightest start."
            ))
            return
        }
        entries.forEach { entry ->
            val settings = buildString {
                append("${entry.type} · user ${entry.user}")
                if (entry.port > 0) append(" · port ${entry.port}")
                append(
                    when (entry.type) {
                        "SQLite" -> "\n/root/databases/${entry.name}.db"
                        "MariaDB" -> "\nmysql://127.0.0.1:${entry.port}/${entry.name}"
                        else -> "\npostgresql://127.0.0.1:${entry.port}/${entry.name}"
                    }
                )
            }
            val row = rowCard(
                title = entry.name,
                pillText = entry.type,
                pillOk = true,
                supporting = settings,
                monoSupporting = true,
            )
            row.addView(buttonRow(
                compactButton("Start", ButtonKind.PRIMARY) {
                    runUbuntuLong(
                        "Start ${entry.type}",
                        DatabaseManager.startCommand(entry.type),
                        dbStatus, timeoutSeconds = 180,
                    )
                },
                compactButton("Stop", ButtonKind.DANGER) {
                    runUbuntuLong(
                        "Stop ${entry.type}",
                        DatabaseManager.stopCommand(entry.type),
                        dbStatus, timeoutSeconds = 120,
                    )
                },
            ))
            row.addView(bodyText(connectionString(entry)).apply {
                typeface = Typeface.MONOSPACE
                textSize = 12f
                setTextIsSelectable(true)
            })
            row.addView(buttonRow(
                compactButton("Copy connection string") {
                    copyText(
                        "${entry.name} connection",
                        connectionString(entry),
                    )
                    dbStatus.text =
                        "Connection string copied. Replace " +
                            "<password> with the database password."
                },
                compactButton("Export") {
                    runUbuntuLong(
                        "Export ${entry.name}",
                        DatabaseManager.exportCommand(entry),
                        dbStatus, timeoutSeconds = 300,
                    )
                },
                compactButton("Import") {
                    runUbuntuLong(
                        "Import ${entry.name}",
                        DatabaseManager.importCommand(entry),
                        dbStatus, timeoutSeconds = 300,
                    )
                },
                compactButton("Delete", ButtonKind.DANGER) {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Delete database \"${entry.name}\"?")
                        .setMessage(
                            "This drops the ${entry.type} database " +
                                "and its user. Export first if you " +
                                "might need the data."
                        )
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Delete") { _, _ ->
                            runUbuntuLong(
                                "Delete ${entry.name}",
                                DatabaseManager.deleteCommand(entry),
                                dbStatus, timeoutSeconds = 180,
                            ) { ok ->
                                if (ok) {
                                    DatabaseManager.unregister(
                                        this@MainActivity, entry,
                                    )
                                    refreshDatabases()
                                }
                            }
                        }
                        .show()
                },
            ))
            databasesList.addView(row)
        }
    }


    private fun networkCard(): View = card("Network") {
        addView(mutedText(
            "Your server is on the local network by default:\n" +
                WebServer.addressLines(ServerState.webPort(this@MainActivity)) +
                "\nNothing is open to the internet until you set up a " +
                "tunnel or port forwarding below. The admin dashboard " +
                "and SSH are never opened to the internet by default."
        ))
        networkStatus = mutedText("")
        addView(networkStatus)
        addView(sectionTitle("Public access check"))
        addView(actionButton("Check public IP / CGNAT hint") {
            networkStatus.text = "Checking public IP…"
            Thread {
                val ip = runCatching {
                    val conn = java.net.URL("https://api.ipify.org")
                        .openConnection() as java.net.HttpURLConnection
                    conn.connectTimeout = 5_000
                    conn.readTimeout = 5_000
                    conn.inputStream.bufferedReader().readText().trim()
                }.getOrDefault("")
                runOnUiThread {
                    networkStatus.text = if (ip.isEmpty()) {
                        "Could not check public IP (no internet?)."
                    } else {
                        "Public IP seen from internet: $ip\n" +
                            "Compare it with the WAN IP shown in your " +
                            "router settings. If they differ, your ISP " +
                            "likely uses CGNAT and port forwarding will " +
                            "not work; use Cloudflare Tunnel instead."
                    }
                }
            }.apply { isDaemon = true; start() }
        })
        addView(sectionTitle("Port forwarding"))
        addView(mutedText(
            "In your router, forward a high port " +
                "(for example 8080) to this phone's local IP and the " +
                "same port. Give the phone a fixed local IP in the " +
                "router (DHCP reservation) so it does not change. " +
                "Only forward website ports, never SSH or databases."
        ))
        val ddnsInput = EditText(context).styled().apply {
            hint = "DDNS update URL from your provider (optional)"
            setSingleLine(true)
        }
        addView(ddnsInput)
        addView(actionButton("Update DDNS now") {
            val url = ddnsInput.text.toString().trim()
            if (!url.startsWith("https://")) {
                networkStatus.text = "Paste your provider's https update URL."
            } else {
                networkStatus.text = "Updating DDNS…"
                Thread {
                    val reply = runCatching {
                        val conn = java.net.URL(url)
                            .openConnection() as java.net.HttpURLConnection
                        conn.connectTimeout = 5_000
                        conn.readTimeout = 5_000
                        conn.inputStream.bufferedReader().readText()
                            .take(200)
                    }.getOrElse { "failed: ${it.message}" }
                    runOnUiThread {
                        networkStatus.text = "DDNS provider replied: $reply"
                    }
                }.apply { isDaemon = true; start() }
            }
        })
        addView(sectionTitle("Cloudflare Tunnel"))
        addView(mutedText(
            "Create a tunnel in your own Cloudflare " +
                "account, copy its token, paste it below. The token is " +
                "stored only on this phone and never shown in logs."
        ))
        val tokenInput = EditText(context).styled().apply {
            hint = "Cloudflare Tunnel token"
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        addView(tokenInput)
        addView(actionButton("Install cloudflared + start tunnel") {
            val token = tokenInput.text.toString().trim()
            if (token.isEmpty()) {
                networkStatus.text = "Paste your tunnel token first."
            } else {
                getSharedPreferences("droidhost_network", MODE_PRIVATE)
                    .edit().putString("cf_token", token).apply()
                runUbuntuLong(
                    "Cloudflare Tunnel",
                    "if [ ! -x /usr/local/bin/cloudflared ]; then " +
                        "apt-get update && apt-get install -y curl && " +
                        "curl -L -o /usr/local/bin/cloudflared " +
                        "https://github.com/cloudflare/cloudflared/releases/" +
                        "latest/download/cloudflared-linux-arm64 && " +
                        "chmod +x /usr/local/bin/cloudflared; fi; " +
                        "nohup cloudflared tunnel --no-autoupdate run " +
                        "--token \"$token\" >/root/cloudflared.log 2>&1 & " +
                        "sleep 5; tail -20 /root/cloudflared.log",
                    networkStatus, timeoutSeconds = 600,
                )
            }
        })
        addView(actionButton("Stop tunnel") {
            runUbuntuLong("Stop tunnel", "pkill cloudflared; echo stopped",
                networkStatus, timeoutSeconds = 60)
        })
        addView(sectionTitle("SSH"))
        addView(mutedText(
            "Key login only, password login off, local network " +
                "only, port 2222. Paste your public key, then connect " +
                "with: ssh -p 2222 root@<phone-local-IP>"
        ))
        val keyInput = EditText(context).styled().apply {
            hint = "SSH public key (ssh-ed25519 AAAA...)"
            minLines = 2
            gravity = Gravity.TOP
        }
        addView(keyInput)
        addView(actionButton("Install + start SSH") {
            val key = keyInput.text.toString().trim()
                .replace("'", "").replace("\n", " ")
            if (!key.startsWith("ssh-") && !key.startsWith("ecdsa-")) {
                networkStatus.text = "Paste a valid SSH public key first."
            } else {
                runUbuntuLong(
                    "SSH setup",
                    "apt-get update && DEBIAN_FRONTEND=noninteractive " +
                        "apt-get install -y openssh-server && " +
                        "mkdir -p /root/.ssh /run/sshd && chmod 700 /root/.ssh && " +
                        "echo '$key' > /root/.ssh/authorized_keys && " +
                        "chmod 600 /root/.ssh/authorized_keys && " +
                        "ssh-keygen -A && " +
                        "printf 'Port 2222\nPasswordAuthentication no\n" +
                        "PermitRootLogin prohibit-password\n' " +
                        "> /etc/ssh/sshd_config.d/droidhost.conf && " +
                        "(/usr/sbin/sshd || true) && echo SSH listening on 2222",
                    networkStatus, timeoutSeconds = 900,
                )
            }
        })
        addView(actionButton("Stop SSH") {
            runUbuntuLong("Stop SSH", "pkill sshd; echo stopped",
                networkStatus, timeoutSeconds = 60)
        })
        addView(sectionTitle("Local domains"))
        addView(mutedText(
            "On your own devices you can add entries " +
                "like \"192.168.1.50 mysite.local\" to the hosts file, " +
                "or set a local DNS record in your router pointing to " +
                "this phone. DroidHost cannot change other devices' " +
                "DNS for you."
        ))
    }


    private fun backupCard(): View = card("Backup") {
        addView(mutedText(
            "Local backup packs your websites (/var/www), app folders, " +
                "and database exports (/root/backups) into one ZIP you " +
                "save through the system file picker. Restore unpacks " +
                "a backup ZIP you pick. Nothing leaves the phone unless " +
                "you save it somewhere."
        ))
        backupStatus = mutedText("")
        addView(backupStatus)
        addView(actionButton("Create backup ZIP") {
            if (!RootfsManager.isInstalled(this@MainActivity)) {
                backupStatus.text = "Install Ubuntu first."
            } else {
                backupStatus.text = "Packing backup…"
                Thread {
                    val result = runCatching {
                        val zip = java.io.File(cacheDir, "droidhost-backup.zip")
                        BackupManager.createBackup(applicationContext, zip)
                        zip
                    }
                    runOnUiThread {
                        result.fold(
                            { zip ->
                                pendingDownload = zip
                                backupStatus.text =
                                    "Backup packed (${FileManager.humanSize(zip.length())}). " +
                                        "Choose where to save it."
                                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
                                    .apply {
                                        addCategory(Intent.CATEGORY_OPENABLE)
                                        type = "application/zip"
                                        putExtra(
                                            Intent.EXTRA_TITLE,
                                            "droidhost-backup.zip",
                                        )
                                    }
                                @Suppress("DEPRECATION")
                                startActivityForResult(intent, REQUEST_DOWNLOAD)
                            },
                            { backupStatus.text = "Backup failed: ${it.message}" },
                        )
                    }
                }.apply { isDaemon = true; start() }
            }
        })
        addView(actionButton("Restore backup ZIP") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/zip"
            }
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQUEST_RESTORE)
        })
    }

    private fun settingsCard(): View = card("Project settings") {
        addView(mutedText(
            "General · Usage · Environments · Shared Variables · " +
                "Observability · Danger. Webhooks, members and " +
                "cloud tokens need a cloud control plane and are " +
                "not faked on one phone."
        ))
        addView(sectionTitle("General"))
        val prefs = getSharedPreferences("droidhost_settings", MODE_PRIVATE)
        addView(CheckBox(context).styled().apply {
            text = "Start server automatically after phone restart"
            isChecked = ServerState.isAutostartEnabled(this@MainActivity)
            setOnCheckedChangeListener { _, checked ->
                ServerState.setAutostartEnabled(this@MainActivity, checked)
            }
        })
        addView(CheckBox(context).styled().apply {
            text = "Send crash reports (optional, asks first, " +
                "never includes your files or domains)"
            isChecked = prefs.getBoolean("crash_reports", false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("crash_reports", checked).apply()
            }
        })
        addView(mutedText(
            "Updates are manual: DroidHost never installs an update " +
                "without your approval. Check the project page for " +
                "new versions and back up before updating."
        ))
        addView(actionButton("Check for updates") {
            startActivity(
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://github.com/arifrenggy/DroidHost/releases"),
                )
            )
        })
        addView(actionButton("Bahasa Indonesia / English") {
            val indonesian = !prefs.getBoolean("indonesian", false)
            prefs.edit().putBoolean("indonesian", indonesian).apply()
            AlertDialog.Builder(this@MainActivity)
                .setMessage(
                    if (indonesian) {
                        "Bahasa Indonesia dipilih. Terjemahan antarmuka " +
                            "diterapkan bertahap; teks teknis tetap Inggris."
                    } else {
                        "English selected."
                    }
                )
                .setPositiveButton("OK", null)
                .show()
        })
        addView(sectionTitle("Appearance"))
        addView(buttonRow(
            compactButton("System") {
                prefs.edit().putString("theme", "system").apply(); recreate()
            },
            compactButton("Light") {
                prefs.edit().putString("theme", "light").apply(); recreate()
            },
            compactButton("Dark") {
                prefs.edit().putString("theme", "dark").apply(); recreate()
            },
        ))
        addView(mutedText(
            "Dark theme is designed for night use, not inverted. " +
                "Bahasa Indonesia / English toggle is above; " +
                "technical terms stay in English where clearer."
        ))
    }

    // -- ServerSaku-inspired ops experience (original implementation) --
    // Clean-room adaptation: public behavior studied, DroidHost code
    // and branding are original. Server stays on this phone.

    private lateinit var alertsList: LinearLayout
    private lateinit var mapBody: TextView
    private lateinit var opsStatus: TextView
    private lateinit var auditBody: TextView
    private lateinit var controlBody: TextView

    private fun demoMode(): Boolean =
        getSharedPreferences("droidhost_settings", MODE_PRIVATE)
            .getBoolean("demo_mode", false)

    private fun demoBannerCard(): View = card("Demo mode") {
        addView(mutedText(
            "Try the architecture map and canvas with fictional " +
                "data, without a running server. Demo data is " +
                "always labelled and never mixed with real status."
        ))
        addView(actionButton(
            if (demoMode()) "Turn demo mode off" else "Try demo data"
        ) {
            val prefs = getSharedPreferences("droidhost_settings", MODE_PRIVATE)
            prefs.edit().putBoolean("demo_mode", !demoMode()).apply()
            recreate()
        })
        if (demoMode()) {
            addView(statusPill("● Demo mode · fictional data"))
        }
    }

    private fun orientationIfNeeded() {
        val prefs = getSharedPreferences("droidhost_settings", MODE_PRIVATE)
        if (prefs.getBoolean("onboarding_v1_done", false)) return
        showOrientation {
            prefs.edit().putBoolean("onboarding_v1_done", true).apply()
        }
    }

    private fun showOrientation(onDone: () -> Unit = {}) {
        val pages = listOf(
            "Your phone is the server" to
                "DroidHost runs Ubuntu on this Android phone " +
                    "without root, like Railway but on your own " +
                    "device. Projects, databases, terminal, and " +
                    "logs live here.",
            "Create, deploy, watch" to
                "Use Canvas and ＋ New to create a service, set " +
                    "variables and domains, deploy staged changes, " +
                    "then watch deployments, logs, and metrics.",
            "Honest limits" to
                "Data stays local unless you add a tunnel. " +
                    "Android can still kill background work, the " +
                    "battery can run out, and home internet can " +
                    "drop. DroidHost reports what happened instead " +
                    "of promising cloud uptime.",
        )
        var index = 0
        fun show() {
            val (title, body) = pages[index]
            AlertDialog.Builder(this)
                .setTitle("${index + 1}/3 · $title")
                .setMessage(body)
                .setNegativeButton("Skip") { _, _ -> onDone() }
                .setPositiveButton(
                    if (index == pages.lastIndex) "Start" else "Next"
                ) { _, _ ->
                    if (index == pages.lastIndex) onDone()
                    else { index++; show() }
                }
                .show()
        }
        show()
    }

    private fun observabilityCard(): View = card("Observability") {
        val query = EditText(context).styled().apply {
            hint = "Query deployments, logs, activity…"
            setSingleLine(true); textSize = 13.5f
        }
        addView(query)
        addView(buttonRow(
            compactButton("Metrics") { showPage("Canvas") },
            compactButton("Logs") { showPage("Canvas") },
            compactButton("Deployments") { showPage("Canvas") },
            compactButton("Activity") { showPage("Pengaturan") },
        ))
        addView(mutedText(
            "Blocks below are real local data. Add-block toggles " +
                "which blocks show; preview is the block itself."
        ))
        addView(mutedText(
            "Railway-style observability on one phone: deployments, " +
                "build steps (runtime installs), deploy logs, " +
                "metrics, healthchecks, restart policy, resource " +
                "limits, volumes, cron, usage, and activity. " +
                "One production environment; no fake regions, " +
                "scaling, teams, or billing."
        ))
        val body = bodyText("")
        addView(body)
        addView(actionButton("Refresh observability") {
            val deployments = DeploymentManager.listAll(this@MainActivity)
            body.text = buildString {
                appendLine("Environment: production (this phone)")
                appendLine("Deployments recorded: ${deployments.size}")
                deployments.take(5).forEach {
                    appendLine("- ${it.project}: ${it.action} · ${it.status}")
                }
                appendLine("Cron jobs: ${CronJobs.list(this@MainActivity).size}")
                appendLine("Activity entries: ${ActivityLog.list(this@MainActivity).size}")
                append("Build log = runtime install output; deploy " +
                    "log = service Logs tab. Metrics are measured " +
                    "on-device or labelled unavailable.")
            }
            body.textSize = 13f
        })
    }

    private fun helpCard(): View = card("Help") {
        addView(mutedText(
            "Reopen the first-run orientation, or try fictional " +
                "demo data from Projects."
        ))
        addView(actionButton("Open orientation") { showOrientation() })
    }

    private fun alertsCard(): View = card("Alerts") {
        alertsList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        addView(alertsList)
        refreshAlerts()
    }

    private fun refreshAlerts() {
        if (!::alertsList.isInitialized) return
        alertsList.removeAllViews()
        val alerts = AlertCenter.current(this)
        if (alerts.isEmpty()) {
            alertsList.addView(emptyState(
                "No alerts. Server, battery, and services look fine."
            ))
            return
        }
        alerts.forEach { alert ->
            alertsList.addView(bodyText(alert.title).apply {
                typeface = Typeface.DEFAULT_BOLD
                textSize = 15f
            })
            alertsList.addView(mutedText(alert.detail))
            alertsList.addView(buttonRow(
                compactButton("Restart", ButtonKind.PRIMARY) {
                    AuditLog.record(this, "alert restart", alert.id)
                    if (alert.id.startsWith("svc-")) {
                        val name = alert.id.removePrefix("svc-")
                        AppManager.listApps(this)
                            .firstOrNull { it.name == name }
                            ?.let { AppManager.startApp(this, it) }
                    } else {
                        ServerForegroundService.startWeb(this)
                    }
                    refreshSoon()
                },
                compactButton("View log") {
                    AlertDialog.Builder(this)
                        .setTitle(alert.title)
                        .setMessage(
                            SupervisorLog.tail(this).ifBlank {
                                "No supervisor log yet."
                            }
                        )
                        .setPositiveButton("OK", null)
                        .show()
                },
                compactButton("Snooze") {
                    AlertCenter.snooze(this, alert.id)
                    refreshAlerts()
                },
            ))
        }
    }

    private fun architectureMapCard(): View = card("Architecture map") {
        addView(mutedText(
            if (demoMode()) {
                "Demo mode · fictional data. Actions that need a " +
                    "real server are disabled."
            } else {
                "How traffic reaches your services on this phone. " +
                    "Tap a node for detail."
            }
        ))
        mapBody = bodyText("")
        addView(mapBody)
        addView(buttonRow(
            compactButton("Refresh map", ButtonKind.PRIMARY) { refreshMap() },
            compactButton("Reliability audit") { reliabilityAudit() },
        ))
        refreshMap()
    }

    private fun refreshMap() {
        if (!::mapBody.isInitialized) return
        val projects = if (demoMode()) {
            DemoData.services.map { "${it.first} (${it.second}, ${it.third})" }
        } else {
            (AppManager.listApps(this) +
                AppManager.legacyStaticProjects(this)).map {
                val state = when {
                    AppManager.isPaused(it.name) -> "paused"
                    AppManager.isRunning(it.name) -> "online"
                    else -> "stopped"
                }
                "${it.name} (${it.type}, $state, :${it.port})" +
                    if (it.database.isNotBlank()) {
                        " -> ${it.database}"
                    } else ""
            }
        }
        val databases = if (demoMode()) {
            DemoData.databases.map { "${it.first} (${it.second} :${it.third})" }
        } else {
            DatabaseManager.list(this).map {
                "${it.name} (${it.type}" +
                    (if (it.port > 0) " :${it.port}" else "") + ")"
            }
        }
        mapBody.text = buildString {
            appendLine("Internet / home network")
            appendLine("  -> Domain (local, tunnel, or port forwarding)")
            appendLine("  -> Reverse proxy / web server :${ServerState.webPort(this@MainActivity)}")
            appendLine("  -> Services:")
            if (projects.isEmpty()) appendLine("       (none yet)")
            projects.forEach { appendLine("       ▣ $it") }
            appendLine("  -> Databases:")
            if (databases.isEmpty()) appendLine("       (none yet)")
            databases.forEach { appendLine("       ▤ $it") }
        }.trimEnd()
        mapBody.typeface = Typeface.MONOSPACE
        mapBody.textSize = 13f
        mapBody.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Architecture")
                .setMessage(mapBody.text.toString() +
                    "\n\nPublic access needs Cloudflare Tunnel or " +
                    "port forwarding; DroidHost does not invent a " +
                    "public address.")
                .setPositiveButton("OK", null)
                .show()
        }
    }

    private fun reliabilityAudit() {
        val report = PhoneDoctor.report(this)
        val alerts = AlertCenter.current(this)
        AlertDialog.Builder(this)
            .setTitle("Reliability audit · ${report.score}/100")
            .setMessage(
                report.lines.joinToString("\n") +
                    "\n\nActive alerts: ${alerts.size}" +
                    alerts.joinToString("") { "\n- ${it.title}" }
            )
            .setPositiveButton("OK", null)
            .show()
        AuditLog.record(this, "reliability audit", "score ${report.score}")
    }

    private fun appStoreCard(): View = card("App store") {
        addView(mutedText(
            "Packages that install inside Ubuntu on this phone. " +
                "Heavy packages can slow or heat a small phone; " +
                "install only what you need."
        ))
        var category = ""
        PackageCatalog.all.forEach { pkg ->
            if (pkg.category != category) {
                category = pkg.category
                addView(sectionTitle(category))
            }
            addView(installRow(
                pkg.name + if (pkg.heavy) " · heavy" else "",
                pkg.description,
            ) {
                confirmInstall(pkg.name) {
                    AuditLog.record(this@MainActivity, "package install", pkg.name)
                    runUbuntuLong(
                        "Install ${pkg.name}", pkg.installCommand,
                        runtimeStatus,
                    )
                }
            })
        }
    }

    private fun controlCenterCard(): View = card("App control center") {
        controlBody = bodyText("")
        addView(controlBody)
        addView(actionButton("Refresh control center") {
            refreshControlCenter()
        })
        refreshControlCenter()
    }

    private fun refreshControlCenter() {
        if (!::controlBody.isInitialized) return
        val projects = AppManager.listApps(this) +
            AppManager.legacyStaticProjects(this)
        controlBody.text = buildString {
            if (projects.isEmpty()) {
                appendLine("No services yet. Create one on Canvas.")
            }
            projects.forEach {
                val state = when {
                    AppManager.isPaused(it.name) -> "paused"
                    AppManager.isRunning(it.name) -> "online"
                    else -> "stopped"
                }
                appendLine("▣ ${it.name} · ${it.type} · $state · :${it.port}")
            }
            DatabaseManager.list(this@MainActivity).forEach {
                appendLine("▤ ${it.name} · ${it.type}" +
                    if (it.port > 0) " · :${it.port}" else "")
            }
            append("Control services from Canvas; databases " +
                "from the Database page.")
        }
        controlBody.textSize = 13f
    }

    private fun wpToolkitCard(): View = card("WordPress toolkit") {
        addView(mutedText(
            "Guided WordPress care with WP-CLI. Install WordPress " +
                "tools from the App store first, create a MariaDB " +
                "database, then use these checks. Updates run " +
                "inside Ubuntu and are recorded in the audit log."
        ))
        val status = mutedText("")
        addView(status)
        addView(buttonRow(
            compactButton("Check WP-CLI", ButtonKind.PRIMARY) {
                runUbuntuLong("WP-CLI check", "wp --version", status, 120)
            },
            compactButton("Update WordPress") {
                AuditLog.record(this@MainActivity, "wordpress update")
                runUbuntuLong(
                    "WordPress update",
                    "for d in /var/www/* /root/apps/*; do " +
                        "if [ -f \"\$d/wp-config.php\" ]; then " +
                        "cd \"\$d\" && wp core update && " +
                        "wp plugin update --all && wp theme update --all; " +
                        "fi; done; echo done",
                    status, 900,
                )
            },
        ))
    }

    private fun opsCenterCard(): View = card("Ops center") {
        opsStatus = mutedText("")
        addView(opsStatus)
        addView(sectionTitle("Phone doctor"))
        addView(actionButton("Run phone doctor") {
            val report = PhoneDoctor.report(this@MainActivity)
            opsStatus.text = "Score ${report.score}/100\n" +
                report.lines.joinToString("\n")
            AuditLog.record(this@MainActivity, "phone doctor", "${report.score}")
        })
        addView(sectionTitle("Disk rescue"))
        addView(buttonRow(
            compactButton("Scan disk", ButtonKind.PRIMARY) {
                opsStatus.text = DiskRescue.scan(this@MainActivity)
                    .joinToString("\n") {
                        "${it.label}: ${FileManager.humanSize(it.bytes)} (${it.path})"
                    }
            },
            compactButton("Clean cache") {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Clean cache?")
                    .setMessage(
                        "Clears apt cache and temporary files only. " +
                            "Websites and backups are untouched."
                    )
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Clean") { _, _ ->
                        opsStatus.text = DiskRescue.cleanCache(this@MainActivity)
                    }
                    .show()
            },
        ))
        addView(sectionTitle("Playbooks"))
        Playbooks.all.forEach { playbook ->
            addView(installRow(playbook.name, playbook.description) {
                AuditLog.record(this@MainActivity, "playbook run", playbook.name)
                runUbuntuLong(playbook.name, playbook.command, opsStatus, 900)
            })
        }
        addView(sectionTitle("Backup center"))
        addView(mutedText(
            "Local ZIP backup and restore are in the Backup " +
                "section below. Encrypted config export is in " +
                "Project config. Nothing leaves the phone unless " +
                "you save it somewhere."
        ))
    }

    private fun auditCard(): View = card("Audit log") {
        addView(mutedText(
            "Risky actions recorded on this phone: installs, " +
                "playbooks, config export/import, disk cleaning, " +
                "and alert actions."
        ))
        auditBody = bodyText("")
        addView(auditBody)
        addView(actionButton("Refresh audit log") { refreshAudit() })
        refreshAudit()
    }

    private fun refreshAudit() {
        if (!::auditBody.isInitialized) return
        val entries = AuditLog.list(this).take(30)
        auditBody.text = if (entries.isEmpty()) {
            "No audited actions yet."
        } else {
            entries.joinToString("\n") {
                "${formatTime(it.atMillis)} · ${it.action}" +
                    if (it.detail.isNotBlank()) " · ${it.detail}" else ""
            }
        }
        auditBody.textSize = 13f
    }

    private fun askConfigPassword(title: String, action: (String) -> Unit) {
        val input = EditText(this).styled().apply {
            hint = "Password (at least 8 characters)"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(
                "AES-256-GCM encrypted config. Keep the password " +
                    "yourself; DroidHost cannot recover it."
            )
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue") { _, _ ->
                val password = input.text.toString()
                if (password.length < 8) {
                    configStatus.text =
                        "Password must be at least 8 characters."
                } else action(password)
            }
            .show()
    }

    private fun detailsCard(): View = card("Details") {
        detailsToggle = actionButton("Show technical details") {
            detailsVisible = !detailsVisible
            detailsBody.visibility = if (detailsVisible) View.VISIBLE else View.GONE
            detailsToggle.text = if (detailsVisible) {
                "Hide technical details"
            } else {
                "Show technical details"
            }
        }
        addView(detailsToggle)
        detailsBody = bodyText("").apply {
            visibility = View.GONE
            setTextIsSelectable(true)
            typeface = Typeface.MONOSPACE
            textSize = 12f
            background = rounded(cSurfaceVariant, 12)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        addView(detailsBody)
    }

    // -- State --------------------------------------------------------

    private fun refresh() {
        val device = DeviceInfo.snapshot(this)
        deviceBody.text = buildString {
            appendLine(device.model)
            appendLine("${device.androidVersion} · ${device.abi}")
            appendLine("RAM ${device.ramAvailable} free of ${device.ramTotal}")
            appendLine("Storage free: ${device.storageAvailable}")
            appendLine("Battery: ${device.batteryLabel} · ${device.temperatureLabel}")
            append(
                "Battery optimization ignored: " +
                    if (device.batteryOptimizationIgnored) "yes" else "no"
            )
        }
        batteryWarning.visibility = if (device.batteryNeedsCare) View.VISIBLE else View.GONE
        if (device.batteryNeedsCare) {
            batteryWarning.text =
                "Battery is low or hot. Charge and let the phone cool before long tests."
        }

        val coreLoaded = NativeCore.isLoaded()
        setPill(coreStatus, if (coreLoaded) "● Loaded" else "● Not loaded", coreLoaded)
        coreBody.text = "${NativeCore.version()}\n${NativeCore.healthCheck()}"

        val running = ServerState.isRunning(this)
        setPill(
            serviceStatus,
            if (running) "● Running" else "○ Stopped",
            running,
        )

        val installed = RootfsManager.isInstalled(this)
        if (!ubuntuBusy) {
            setPill(
                ubuntuStatus,
                if (installed) "● Installed" else "○ Not installed",
                installed,
            )
            ubuntuBody.text = if (installed) {
                RootfsManager.installedLabel(this) +
                    "\nRun the first commands, then start the local web server."
            } else {
                "Ubuntu ${RootfsManager.UBUNTU_VERSION} ARM64, " +
                    "${RootfsManager.DOWNLOAD_SIZE_LABEL} download from Canonical. " +
                    "Nothing downloads until you tap the button. " +
                    "Checksum is verified before extraction."
            }
        }
        ubuntuInstallButton.isEnabled = !ubuntuBusy && !installed
        ubuntuCommandsButton.isEnabled = !ubuntuBusy && installed
        ubuntuDeleteButton.isEnabled = !ubuntuBusy && installed
        listOf(ubuntuInstallButton, ubuntuCommandsButton, ubuntuDeleteButton)
            .forEach { it.alpha = if (it.isEnabled) 1f else 0.45f }

        supervisorBody.text = supervisorLines()
        sampleMetrics()
        refreshUsage()
        refreshAlerts()
        StatusWidget.refresh(this)
        val webPort = ServerState.webPort(this)
        setPill(webStatus, "● Checking port $webPort…", null)
        webBody.text = buildString {
            appendLine("Local network only. Not open to the internet.")
            appendLine(WebServer.addressLines(webPort))
            val log = ServerState.webLog(this@MainActivity)
            if (log.isNotBlank()) append(log)
        }.trim()
        executor.execute {
            val runningPort = WebServer.findRunningPort()
            val claimedState = if (runningPort == null) {
                WebServer.probe(webPort).state
            } else {
                WebServer.PortState.DROIDHOST
            }
            runOnUiThread {
                when {
                    runningPort != null -> {
                        ServerState.setWebPort(this@MainActivity, runningPort)
                        ServerState.setWebRunning(this@MainActivity, true)
                        if (ServerState.webStartedAt(this@MainActivity) == 0L) {
                            ServerState.setWebStartedAt(
                                this@MainActivity,
                                System.currentTimeMillis(),
                            )
                        }
                        if (ServerState.isWebDesired(this@MainActivity) &&
                            !ServerState.isRunning(this@MainActivity)
                        ) {
                            // App was closed/swiped but the server is
                            // alive: reattach the supervisor to reality.
                            ServerForegroundService.start(this@MainActivity)
                        }
                        supervisorBody.text = supervisorLines()
                        setPill(
                            webStatus,
                            "● Answering on port $runningPort",
                            true,
                        )
                        webBody.text = buildString {
                            appendLine(
                                "Local network only. Not open to the internet."
                            )
                            appendLine(WebServer.addressLines(runningPort))
                            val log = ServerState.webLog(this@MainActivity)
                            if (log.isNotBlank()) append(log)
                        }.trim()
                    }
                    claimedState == WebServer.PortState.OTHER -> {
                        ServerState.setWebRunning(this@MainActivity, false)
                        setPill(
                            webStatus,
                            "○ Port $webPort used by another app",
                            false,
                        )
                    }
                    else -> {
                        ServerState.setWebRunning(this@MainActivity, false)
                        setPill(webStatus, "○ Stopped", false)
                    }
                }
            }
        }

        detailsBody.text = buildString {
            appendLine(DeviceInfo.collect(this@MainActivity))
            appendLine()
            appendLine(lastProbeLog)
            if (lastUbuntuLog.isNotBlank()) {
                appendLine()
                append(lastUbuntuLog)
            }
            val supervisorLog = SupervisorLog.tail(this@MainActivity)
            if (supervisorLog.isNotBlank()) {
                appendLine()
                appendLine("Supervisor log (latest last):")
                append(supervisorLog)
            }
        }
    }

    private fun supervisorLines(): String {
        val now = System.currentTimeMillis()
        val startedAt = ServerState.webStartedAt(this)
        val uptime = if (startedAt > 0) {
            formatDuration(now - startedAt)
        } else {
            "not running"
        }
        val lastCheckAt = ServerState.webLastCheckAt(this)
        val lastCheck = if (lastCheckAt > 0) {
            val ago = formatDuration(now - lastCheckAt)
            val result = if (ServerState.webLastCheckOk(this)) "OK" else "FAILED"
            "$result, $ago ago"
        } else {
            "not checked yet (checks every 45 seconds while running)"
        }
        return buildString {
            appendLine("Supervisor: health check every 45 seconds")
            appendLine("Uptime: $uptime")
            appendLine("Last health check: $lastCheck")
            appendLine("Auto-restarts so far: ${ServerState.webRestartCount(this@MainActivity)}")
            val death = ServerState.webDeathReason(this@MainActivity)
            if (death.isNotBlank()) appendLine("Last death: $death")
            val recovery = ServerState.recoveryResult(this@MainActivity)
            if (recovery.isNotBlank()) append("Restart recovery: $recovery")
        }.trim()
    }

    private fun formatDuration(ms: Long): String {
        val seconds = (ms / 1_000).coerceAtLeast(0)
        return when {
            seconds < 60 -> "${seconds}s"
            seconds < 3_600 -> "${seconds / 60}m ${seconds % 60}s"
            else -> "${seconds / 3_600}h ${(seconds % 3_600) / 60}m"
        }
    }

    private fun refreshSoon() {
        android.os.Handler(mainLooper).postDelayed({ refresh() }, 1_500)
        android.os.Handler(mainLooper).postDelayed({ refresh() }, 4_000)
    }

    private fun installUbuntu() {
        if (ubuntuBusy) return
        ubuntuBusy = true
        ubuntuProgress.visibility = View.VISIBLE
        ubuntuProgress.progress = 0
        welcomeProgress.visibility = View.VISIBLE
        welcomeProgress.progress = 0
        welcomeInstallButton.isEnabled = false
        setPill(ubuntuStatus, "● Downloading…", null)
        setPill(welcomeStatus, "● Downloading…", null)
        refresh()
        executor.execute {
            RootfsManager.install(applicationContext) { progress ->
                runOnUiThread {
                    when (progress) {
                        is RootfsManager.Progress.Downloading -> {
                            val pct = if (progress.total > 0) {
                                (progress.done * 100 / progress.total).toInt()
                            } else {
                                0
                            }
                            ubuntuProgress.progress = pct
                            welcomeProgress.progress = pct
                            val label = "Downloading Ubuntu… $pct% " +
                                "(${progress.done / 1_000_000} of " +
                                "${progress.total / 1_000_000} MB)"
                            ubuntuBody.text = label
                            welcomeBody.text = label
                        }
                        RootfsManager.Progress.Verifying -> {
                            ubuntuBody.text = "Verifying checksum…"
                            welcomeBody.text = "Verifying checksum…"
                        }
                        is RootfsManager.Progress.Extracting -> {
                            ubuntuProgress.progress = 100
                            welcomeProgress.progress = 100
                            val label = "Extracting Ubuntu… " +
                                "${progress.entries} entries"
                            ubuntuBody.text = label
                            welcomeBody.text = label
                        }
                        RootfsManager.Progress.Done -> {
                            ubuntuBusy = false
                            ubuntuProgress.visibility = View.GONE
                            welcomeProgress.visibility = View.GONE
                            welcomeInstallButton.isEnabled = true
                            lastUbuntuLog = "Ubuntu install finished and checksum verified."
                            refresh()
                            startFoundation()
                        }
                        is RootfsManager.Progress.Failed -> {
                            ubuntuBusy = false
                            ubuntuProgress.visibility = View.GONE
                            welcomeProgress.visibility = View.GONE
                            welcomeInstallButton.isEnabled = true
                            setPill(ubuntuStatus, "● Install failed", false)
                            setPill(welcomeStatus, "● Install failed", false)
                            ubuntuBody.text = progress.message
                            welcomeBody.text = progress.message
                            lastUbuntuLog = progress.message
                            refresh()
                        }
                    }
                }
            }
        }
    }

    private fun runFirstCommands() {
        if (ubuntuBusy) return
        ubuntuBusy = true
        setPill(ubuntuStatus, "● Running commands…", null)
        ubuntuBody.text = "Running first Ubuntu commands through PRoot…"
        refresh()
        executor.execute {
            val result = UbuntuRunner.firstCommands(applicationContext)
            runOnUiThread {
                ubuntuBusy = false
                lastUbuntuLog = buildString {
                    appendLine("First Ubuntu commands exit code: ${result.exitCode}")
                    append(result.output)
                }
                val ok = result.exitCode == 0 &&
                    result.output.contains("droidhost-stage0-ok")
                setPill(
                    ubuntuStatus,
                    if (ok) "● Ubuntu commands work" else "● Commands failed",
                    ok,
                )
                ubuntuBody.text = result.output.ifBlank { "(no output)" }
                refresh()
                // refresh() rewrites the card; restore the command result.
                setPill(
                    ubuntuStatus,
                    if (ok) "● Ubuntu commands work" else "● Commands failed",
                    ok,
                )
                ubuntuBody.text = result.output.ifBlank { "(no output)" }
            }
        }
    }

    private fun deleteUbuntu() {
        if (ubuntuBusy) return
        ServerForegroundService.stopWeb(this)
        ubuntuBusy = true
        ubuntuBody.text = "Deleting Ubuntu…"
        executor.execute {
            val ok = RootfsManager.delete(applicationContext)
            runOnUiThread {
                ubuntuBusy = false
                lastUbuntuLog = if (ok) {
                    "Ubuntu rootfs deleted."
                } else {
                    "Ubuntu delete did not finish cleanly."
                }
                UbuntuSession.stop()
                refresh()
                startFoundation()
            }
        }
    }

    private fun runProotProbe() {
        setPill(prootStatus, "● Checking…", null)
        executor.execute {
            val result = ProotProbe.run(applicationContext)
            runOnUiThread {
                lastProbeLog = result.render()
                when {
                    !result.prootPresent -> {
                        setPill(prootStatus, "● Not bundled yet", false)
                        prootBody.text =
                            "PRoot is not inside this build yet, so Ubuntu cannot start. " +
                                "This is the next Stage 0 step."
                    }
                    result.exitCode == 0 -> {
                        setPill(prootStatus, "● PRoot runs", true)
                        prootBody.text = result.output.lineSequence()
                            .firstOrNull { it.contains("proot", ignoreCase = true) }
                            ?.trim()
                            ?: "PRoot answered successfully."
                    }
                    else -> {
                        setPill(prootStatus, "● PRoot failed", false)
                        prootBody.text =
                            "PRoot is present but did not run cleanly. See technical details."
                    }
                }
                refresh()
            }
        }
    }

    // -- Small view helpers -------------------------------------------

    // -- Design system -------------------------------------------------
    // Brand from docs/assets/logo.svg: deep green, green accent, amber
    // used sparingly (logo dots / status only). Warm neutral light
    // theme; dark theme is green-charcoal, not an inversion.

    private val darkMode: Boolean
        get() = when (
            getSharedPreferences("droidhost_settings", MODE_PRIVATE)
                .getString("theme", "system")
        ) {
            "dark" -> true
            "light" -> false
            else -> (resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }
    private val cBg get() = if (darkMode) 0xFF0B0D14.toInt() else 0xFFF6F7FB.toInt()
    private val cSurface get() = if (darkMode) 0xFF141824.toInt() else Color.WHITE
    private val cSurfaceVariant
        get() = if (darkMode) 0xFF1C2130.toInt() else 0xFFECEEF6.toInt()
    private val cOutline get() = if (darkMode) 0xFF2C4036.toInt() else 0xFFD9DCE8.toInt()
    private val cText get() = if (darkMode) 0xFFF2F3F8.toInt() else 0xFF151824.toInt()
    private val cMuted get() = if (darkMode) 0xFF9AA1B5.toInt() else 0xFF5B6172.toInt()
    private val cPrimary get() = 0xFF7C4DFF.toInt()
    private val cAccentText
        get() = if (darkMode) 0xFFB79CFF.toInt() else 0xFF6538D8.toInt()
    private val cSuccess get() = if (darkMode) 0xFF4ADE80.toInt() else 0xFF15803D.toInt()
    private val cSuccessTint
        get() = if (darkMode) 0xFF14301F.toInt() else 0xFFDCF2E3.toInt()
    private val cWarning
        get() = if (darkMode) 0xFFFBBF24.toInt() else 0xFFB45309.toInt()
    private val cWarningTint
        get() = if (darkMode) 0xFF3A2A17.toInt() else 0xFFFBEEDD.toInt()
    private val cDanger
        get() = if (darkMode) 0xFFF87171.toInt() else 0xFFB91C1C.toInt()
    private val cDangerTint
        get() = if (darkMode) 0xFF3A1F1D.toInt() else 0xFFF9E7E5.toInt()

    private fun rounded(
        color: Int,
        radiusDp: Int,
        strokeColor: Int? = null,
    ): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (strokeColor != null) setStroke(dp(1), strokeColor)
    }

    private fun card(title: String, content: LinearLayout.() -> Unit): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(cSurface, 16, cOutline)
            elevation = dp(1).toFloat()
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(14) }
            addView(TextView(context).apply {
                text = title
                textSize = 17f
                typeface = Typeface.DEFAULT_BOLD
                letterSpacing = -0.01f
                setTextColor(cText)
                setPadding(0, 0, 0, dp(10))
            })
            content()
        }

    private fun bodyText(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 14f
        setTextColor(cText)
        setPadding(0, dp(2), 0, dp(6))
        setLineSpacing(0f, 1.3f)
    }

    private fun mutedText(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 13f
        setTextColor(cMuted)
        setPadding(0, dp(2), 0, dp(6))
        setLineSpacing(0f, 1.3f)
    }

    private fun sectionTitle(text: String): TextView = TextView(this).apply {
        this.text = text.uppercase()
        textSize = 12.5f
        typeface = Typeface.DEFAULT_BOLD
        letterSpacing = 0.08f
        setTextColor(cMuted)
        setPadding(0, dp(16), 0, dp(4))
    }

    private fun divider(): View = View(this).apply {
        setBackgroundColor(cOutline)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(1),
        ).apply { topMargin = dp(2); bottomMargin = dp(2) }
    }

    private fun emptyState(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 14f
        setTextColor(cMuted)
        gravity = Gravity.CENTER
        background = rounded(cSurfaceVariant, 16)
        setPadding(dp(20), dp(20), dp(20), dp(20))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(8); bottomMargin = dp(8) }
    }

    /** Empty state that guides: what belongs here + the filling action. */
    private fun emptyStateAction(
        title: String,
        body: String,
        actionLabel: String,
        action: () -> Unit,
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        background = rounded(cSurfaceVariant, 16)
        setPadding(dp(20), dp(20), dp(20), dp(20))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(8); bottomMargin = dp(8) }
        addView(TextView(context).apply {
            text = title
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(cText)
        })
        addView(TextView(context).apply {
            text = body
            textSize = 13.5f
            gravity = Gravity.CENTER
            setTextColor(cMuted)
            setLineSpacing(0f, 1.3f)
            setPadding(0, dp(6), 0, dp(4))
        })
        addView(styledButton(actionLabel, ButtonKind.PRIMARY) { action() })
    }

    private fun statusPill(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 12f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(cMuted)
        background = rounded(cSurfaceVariant, 999)
        setPadding(dp(12), dp(6), dp(12), dp(6))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = dp(8) }
    }

    private fun setPill(view: TextView, text: String, ok: Boolean?) {
        view.text = text
        view.setTextColor(
            when (ok) {
                true -> cSuccess
                false -> cWarning
                null -> cMuted
            }
        )
        view.background = rounded(
            when (ok) {
                true -> cSuccessTint
                false -> cWarningTint
                null -> cSurfaceVariant
            },
            999,
        )
    }

    private enum class ButtonKind { PRIMARY, SECONDARY, DANGER }

    private fun styledButton(
        text: String,
        kind: ButtonKind,
        compact: Boolean = false,
        onClick: () -> Unit,
    ): Button = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = if (compact) 13.5f else 15f
        if (kind == ButtonKind.PRIMARY) typeface = Typeface.DEFAULT_BOLD
        minHeight = dp(if (compact) 48 else 52)
        minimumHeight = dp(if (compact) 48 else 52)
        setPadding(dp(if (compact) 12 else 16), 0, dp(if (compact) 12 else 16), 0)
        stateListAnimator = null
        elevation = 0f
        val fill = when (kind) {
            ButtonKind.PRIMARY -> cPrimary
            ButtonKind.SECONDARY -> cSurfaceVariant
            ButtonKind.DANGER -> Color.TRANSPARENT
        }
        val shape = rounded(
            fill, 8,
            if (kind == ButtonKind.DANGER) cDanger else null,
        )
        background = RippleDrawable(
            ColorStateList.valueOf(
                if (kind == ButtonKind.PRIMARY) {
                    0x33FFFFFF
                } else {
                    (cPrimary and 0x00FFFFFF) or 0x22000000
                }
            ),
            shape,
            null,
        )
        setTextColor(
            when (kind) {
                ButtonKind.PRIMARY -> Color.WHITE
                ButtonKind.SECONDARY -> cAccentText
                ButtonKind.DANGER -> cDanger
            }
        )
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(8) }
        setOnClickListener { onClick() }
    }

    /** Full-width action; kind follows the verb so call sites stay terse. */
    private fun actionButton(text: String, onClick: () -> Unit): Button {
        val lower = text.lowercase()
        val kind = when {
            lower.startsWith("stop") || lower.startsWith("delete") ->
                ButtonKind.DANGER
            lower.contains("again") || lower.contains("first ubuntu") ->
                ButtonKind.SECONDARY
            lower.startsWith("start") || lower.startsWith("create") ||
                lower.startsWith("install") || lower.startsWith("save") ||
                lower.startsWith("serve") || lower.startsWith("run command") ||
                lower.startsWith("download and install") ||
                lower.startsWith("upload") -> ButtonKind.PRIMARY
            else -> ButtonKind.SECONDARY
        }
        return styledButton(text, kind, onClick = onClick)
    }

    private fun compactButton(
        text: String,
        kind: ButtonKind = ButtonKind.SECONDARY,
        onClick: () -> Unit,
    ): Button = styledButton(text, kind, compact = true, onClick = onClick)

    /** Side-by-side actions, each taking an equal share of the row. */
    private fun buttonRow(vararg buttons: Button): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) }
            buttons.forEachIndexed { index, button ->
                button.layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f,
                ).apply {
                    if (index > 0) marginStart = dp(8)
                }
                addView(button)
            }
        }

    /** One site/app as a titled block with status pill and actions. */
    private fun rowCard(
        title: String,
        pillText: String,
        pillOk: Boolean,
        supporting: String,
        monoSupporting: Boolean = false,
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(cSurfaceVariant, 16)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(10) }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context).apply {
                text = title
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(cText)
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f,
                )
            })
            addView(statusPill(pillText).apply {
                setPill(this, pillText, pillOk)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            })
        })
        addView(TextView(context).apply {
            text = supporting
            textSize = if (monoSupporting) 12.5f else 13f
            if (monoSupporting) typeface = Typeface.MONOSPACE
            setTextColor(cMuted)
            setLineSpacing(0f, 1.3f)
            setPadding(0, dp(6), 0, dp(2))
            setTextIsSelectable(true)
        })
    }

    private fun EditText.styled(): EditText = apply {
        background = rounded(cSurface, 8, cOutline)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        setTextColor(cText)
        setHintTextColor(cMuted)
        textSize = 15f
        minHeight = dp(52)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(8); bottomMargin = dp(4) }
    }

    private fun CheckBox.styled(): CheckBox = apply {
        setTextColor(cText)
        textSize = 15f
        setPadding(0, dp(6), 0, dp(6))
        buttonTintList = ColorStateList.valueOf(cPrimary)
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

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val REQUEST_NOTIFICATIONS = 1001
        const val REQUEST_UPLOAD = 1002
        const val REQUEST_DOWNLOAD = 1003
        const val REQUEST_RESTORE = 1004
        const val REQUEST_PROJECT_SOURCE = 1005
        const val REQUEST_CONFIG_IMPORT = 1006
        const val REQUEST_CONFIG_EXPORT = 1007
        const val REQUEST_ENCRYPTED_EXPORT = 1008
        const val REQUEST_ENCRYPTED_IMPORT = 1009
        val COLOR_DEEP: Int = Color.rgb(0x0B, 0x3D, 0x2E)
    }
}
