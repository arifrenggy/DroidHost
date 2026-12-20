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
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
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
 * Stage 0 dashboard-style test screen.
 *
 * Cards show device facts, Rust core status, test-service controls,
 * and the PRoot probe. Raw paths and full logs hide behind a details
 * toggle. No web server is opened in this build; server logic stays
 * out of the UI (Kotlin = Android lifecycle, Rust = supervision).
 */
class MainActivity : ComponentActivity() {

    private val executor = Executors.newSingleThreadExecutor()
    private val pages = mutableMapOf<String, LinearLayout>()
    private val navItems = mutableMapOf<String, NavItem>()
    private var currentPage = "Dashboard"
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

    private lateinit var appsList: LinearLayout
    private lateinit var appsStatus: TextView
    private var selectedAppType = "PHP"

    private lateinit var filesList: LinearLayout
    private lateinit var filesPathLabel: TextView
    private lateinit var filesStatus: TextView
    private var filesGuestPath = "/root"
    private var pendingDownload: java.io.File? = null

    private lateinit var sitesList: LinearLayout
    private lateinit var siteNameInput: EditText
    private lateinit var siteEditor: EditText
    private lateinit var sitesStatus: TextView
    private var editingSite: String? = null

    private lateinit var terminalInput: EditText
    private lateinit var terminalOutput: TextView
    private var terminalProcess: Process? = null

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
        root.addView(topBar())
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        // Professional multi-page layout. Stage 0 debug cards
        // (PRoot probe, test service, technical details, Rust core)
        // live only under Settings > Diagnostics.
        addPage(content, "Dashboard") {
            addView(webCard())
            addView(deviceCard())
        }
        addPage(content, "Websites") {
            addView(sitesCard())
            addView(appsCard())
        }
        addPage(content, "Terminal") { addView(terminalCard()) }
        addPage(content, "Files") { addView(filesCard()) }
        addPage(content, "Databases") { addView(databasesCard()) }
        addPage(content, "Network") { addView(networkCard()) }
        addPage(content, "Settings") {
            addView(ubuntuCard())
            addView(backupCard())
            addView(settingsCard())
            addView(card("Diagnostics") {
                addView(mutedText(
                    "Technical checks for troubleshooting. Normal use " +
                        "does not need this section."
                ))
            })
            addView(coreCard())
            addView(serviceCard())
            addView(prootCard())
            addView(detailsCard())
        }
        addPage(content, "More") { addView(moreCard()) }
        contentScroll = ScrollView(this).apply {
            setBackgroundColor(cBg)
            isFillViewport = true
            addView(content)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f,
            )
        }
        root.addView(contentScroll)
        root.addView(bottomNav())
        setContentView(root)
        showPage("Dashboard")
        onBackPressedDispatcher.addCallback(
            this,
            object : androidx.activity.OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    when (currentPage) {
                        "Databases", "Network", "Settings" -> showPage("More")
                        "Dashboard" -> {
                            isEnabled = false
                            onBackPressedDispatcher.onBackPressed()
                        }
                        else -> showPage("Dashboard")
                    }
                }
            },
        )
        refresh()
        runProotProbe()
        firstRunSetupIfNeeded()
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
            setBackgroundColor(cSurface)
            elevation = dp(8).toFloat()
            setPadding(dp(8), dp(6), dp(8), dp(8))
        }
        listOf(
            Triple("Dashboard", R.drawable.ic_nav_home, "Dashboard"),
            Triple("Websites", R.drawable.ic_nav_sites, "Websites"),
            Triple("Terminal", R.drawable.ic_nav_terminal, "Terminal"),
            Triple("Files", R.drawable.ic_nav_files, "Files"),
            Triple("More", R.drawable.ic_nav_more, "More"),
        ).forEach { (name, iconRes, label) ->
            val icon = ImageView(this).apply {
                setImageResource(iconRes)
                layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
                contentDescription = label
            }
            val pill = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(4), dp(16), dp(4))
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
        val highlighted = when (name) {
            "Databases", "Network", "Settings", "More" -> "More"
            else -> name
        }
        navItems.forEach { (dest, item) ->
            val selected = dest == highlighted
            item.pill.background = if (selected) {
                rounded(cSuccessTint, 999)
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
                "Dashboard" -> "Your home server at a glance"
                "Websites" -> "Static sites and apps"
                "Terminal" -> "Ubuntu command line"
                "Files" -> "Files inside Ubuntu"
                "Databases" -> "SQLite, MariaDB, PostgreSQL"
                "Network" -> "Local access, tunnel, SSH"
                "Settings" -> "Ubuntu, backup, diagnostics"
                else -> "Databases, network, settings"
            }
        }
        if (::contentScroll.isInitialized) {
            contentScroll.post { contentScroll.scrollTo(0, 0) }
        }
        if (name == "Files") refreshFiles()
        if (name == "Websites") refreshSites()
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
        })
    }

    private fun moreCard(): View = card("More") {
        addView(menuRow(
            R.drawable.ic_nav_database, "Databases",
            "SQLite, MariaDB and PostgreSQL",
        ) { showPage("Databases") })
        addView(divider())
        addView(menuRow(
            R.drawable.ic_nav_network, "Network",
            "Local access, Cloudflare Tunnel, SSH",
        ) { showPage("Network") })
        addView(divider())
        addView(menuRow(
            R.drawable.ic_nav_settings, "Settings",
            "Ubuntu, backup and diagnostics",
        ) { showPage("Settings") })
        addView(mutedText(
            "DroidHost 0.2.0-mvp · Free and open source (GPLv3). " +
                "No locked features; donations only."
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
        })
    }

    private fun menuRow(
        iconRes: Int,
        title: String,
        subtitle: String,
        onClick: () -> Unit,
    ): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isClickable = true
        isFocusable = true
        contentDescription = title
        setPadding(0, dp(10), 0, dp(10))
        setOnClickListener { onClick() }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = rounded(cSurfaceVariant, 12)
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            addView(ImageView(context).apply {
                setImageResource(iconRes)
                setColorFilter(cAccentText)
                layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
            })
        })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f,
            ).apply { marginStart = dp(14) }
            addView(TextView(context).apply {
                text = title
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(cText)
            })
            addView(TextView(context).apply {
                text = subtitle
                textSize = 13f
                setTextColor(cMuted)
            })
        })
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_chevron)
            setColorFilter(cMuted)
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
        })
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



    private fun sitesCard(): View = card("Static websites") {
        addView(mutedText(
            "Sites live inside Ubuntu at /var/www. One site is served " +
                "at a time on the local web port, local network only."
        ))
        sitesStatus = mutedText("")
        addView(sitesStatus)
        siteNameInput = EditText(context).styled().apply {
            hint = "New site name, e.g. my-site"
            setSingleLine(true)
        }
        addView(siteNameInput)
        addView(actionButton("Create site") {
            val name = siteNameInput.text.toString().trim().lowercase()
            val error = SiteManager.createSite(this@MainActivity, name)
            if (error != null) {
                sitesStatus.text = error
            } else {
                siteNameInput.text.clear()
                sitesStatus.text = "Site \"$name\" created with a starter page."
                refreshSites()
            }
        })
        sitesList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        addView(sitesList)
        addView(sectionTitle("index.html editor"))
        addView(mutedText("Tap Edit on a site first, then save here."))
        siteEditor = EditText(context).styled().apply {
            background = rounded(cSurfaceVariant, 12, cOutline)
            typeface = Typeface.MONOSPACE
            textSize = 12f
            minLines = 8
            gravity = Gravity.TOP
        }
        addView(siteEditor)
        addView(actionButton("Save index.html") {
            val name = editingSite
            if (name == null) {
                sitesStatus.text = "Tap Edit on a site first."
            } else if (SiteManager.writeIndex(
                    this@MainActivity, name, siteEditor.text.toString(),
                )
            ) {
                sitesStatus.text =
                    "Saved index.html for \"$name\". Refresh the browser to see it."
            } else {
                sitesStatus.text = "Could not save index.html for \"$name\"."
            }
        })
    }

    private fun refreshSites() {
        if (!::sitesList.isInitialized) return
        sitesList.removeAllViews()
        val sites = SiteManager.listSites(this)
        val selected = SiteManager.selectedSite(this)
        val port = ServerState.webPort(this)
        if (sites.isEmpty()) {
            sitesList.addView(emptyState(
                "No sites yet. Create your first site above; " +
                    "it gets a starter page you can edit here."
            ))
            return
        }
        sites.forEach { name ->
            val isSelected = name == selected
            val row = rowCard(
                title = name,
                pillText = if (isSelected) "● Served" else "○ Not served",
                pillOk = isSelected,
                supporting = if (isSelected) {
                    WebServer.addressLines(port)
                } else {
                    "/var/www/$name"
                },
                monoSupporting = true,
            )
            row.addView(buttonRow(
                compactButton("Serve", ButtonKind.PRIMARY) {
                    SiteManager.setSelectedSite(this@MainActivity, name)
                    requestNotificationPermissionIfNeeded()
                    // Restart so the server picks up the new docroot.
                    ServerForegroundService.stopWeb(this@MainActivity)
                    refreshHandler.postDelayed({
                        ServerForegroundService.startWeb(this@MainActivity)
                        refreshSoon()
                    }, 1_200)
                    sitesStatus.text = "Serving \"$name\" on the local network."
                    refreshSites()
                },
                compactButton("Edit index.html") {
                    editingSite = name
                    siteEditor.setText(
                        SiteManager.readIndex(this@MainActivity, name)
                    )
                    sitesStatus.text = "Editing \"$name\" index.html."
                },
            ))
            row.addView(buttonRow(
                compactButton("Stop serving", ButtonKind.DANGER) {
                    ServerForegroundService.stopWeb(this@MainActivity)
                    sitesStatus.text = "Web server stopped."
                    refreshSoon()
                },
                compactButton("Delete", ButtonKind.DANGER) {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Delete site \"$name\"?")
                        .setMessage(
                            "This permanently deletes /var/www/$name inside Ubuntu."
                        )
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Delete") { _, _ ->
                            if (SiteManager.selectedSite(this@MainActivity) == name) {
                                ServerForegroundService.stopWeb(this@MainActivity)
                            }
                            val ok = SiteManager.deleteSite(this@MainActivity, name)
                            if (editingSite == name) {
                                editingSite = null
                                siteEditor.text.clear()
                            }
                            sitesStatus.text = if (ok) {
                                "Site \"$name\" deleted."
                            } else {
                                "Could not delete \"$name\"."
                            }
                            refreshSites()
                        }
                        .show()
                },
            ))
            sitesList.addView(row)
        }
    }

    private fun terminalCard(): View = card("Ubuntu terminal") {
        addView(mutedText(
            "Runs one command inside Ubuntu through PRoot. Each command " +
                "starts in /root; cd does not carry to the next command yet."
        ))
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(0xFF0B1F18.toInt(), 16)
            setPadding(dp(16), dp(14), dp(16), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) }
        }
        terminalOutput = TextView(context).apply {
            text = ""
            typeface = Typeface.MONOSPACE
            textSize = 12.5f
            setTextColor(0xFFD7E8DF.toInt())
            setLineSpacing(0f, 1.35f)
            minHeight = dp(180)
            gravity = Gravity.TOP
            setTextIsSelectable(true)
        }
        panel.addView(terminalOutput)
        panel.addView(View(context).apply {
            setBackgroundColor(0xFF1E3A2E.toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1),
            ).apply { topMargin = dp(10); bottomMargin = dp(6) }
        })
        val inputRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        inputRow.addView(TextView(context).apply {
            text = "$"
            typeface = Typeface.MONOSPACE
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 15f
            setTextColor(0xFFFFC24B.toInt())
            setPadding(0, 0, dp(8), 0)
        })
        terminalInput = EditText(context).apply {
            hint = "uname -a"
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
                runTerminalCommand()
                true
            }
        }
        inputRow.addView(terminalInput)
        inputRow.addView(compactButton("Run", ButtonKind.PRIMARY) {
            runTerminalCommand()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(8) }
        })
        panel.addView(inputRow)
        addView(panel)
        addView(buttonRow(
            compactButton("Stop command", ButtonKind.DANGER) {
                terminalProcess?.destroyForcibly()
                appendTerminal("(stop requested)")
            },
            compactButton("Clear output") { terminalOutput.text = "" },
        ))
    }

    private fun appendTerminal(line: String) {
        runOnUiThread {
            val current = terminalOutput.text.toString()
            val next = if (current.isEmpty()) line else current + "\n" + line
            // Keep the last ~200 lines so output cannot grow forever.
            terminalOutput.text = next.lineSequence().toList()
                .takeLast(200).joinToString("\n")
        }
    }

    private fun runTerminalCommand() {
        val command = terminalInput.text.toString().trim()
        if (command.isEmpty()) return
        if (!RootfsManager.isInstalled(this)) {
            appendTerminal("Ubuntu is not installed yet. Install it first.")
            return
        }
        if (terminalProcess?.isAlive == true) {
            appendTerminal("A command is still running. Stop it first.")
            return
        }
        appendTerminal("\$ $command")
        terminalInput.text.clear()
        Thread {
            try {
                val process = UbuntuRunner.processBuilder(
                    applicationContext,
                    listOf("/bin/sh", "-c", command),
                ).start()
                terminalProcess = process
                process.inputStream.bufferedReader().forEachLine { line ->
                    appendTerminal(line)
                }
                val code = process.waitFor()
                appendTerminal("(exit code: $code)")
            } catch (error: Exception) {
                appendTerminal(
                    "Could not run command: " +
                        "${error.javaClass.simpleName}: ${error.message}"
                )
            } finally {
                terminalProcess = null
            }
        }.apply { isDaemon = true; start() }
    }


    // -- Pages filled by later MVP slices (honest empty states) ------


    private fun appsCard(): View = card("Apps (PHP, WordPress, Node, Python)") {
        addView(mutedText(
            "Each app gets its own folder, port, environment, and log. " +
                "Runtimes install inside Ubuntu only when you tap install " +
                "(downloads can be tens of MB; use Wi-Fi)."
        ))
        appsStatus = mutedText("")
        addView(appsStatus)
        addView(sectionTitle("Install a runtime"))
        addView(mutedText("Only needed once per runtime."))
        addView(buttonRow(
            *listOf("PHP", "Node.js", "Python").map { runtime ->
                compactButton(runtime) { installRuntime(runtime) }
            }.toTypedArray()
        ))
        addView(sectionTitle("New app"))
        val nameInput = EditText(context).styled().apply {
            hint = "App name, e.g. my-app"
            setSingleLine(true)
        }
        addView(nameInput)
        val typeLabel = bodyText("Type: $selectedAppType")
        addView(typeLabel)
        addView(actionButton("Change app type") {
            val index = AppManager.TYPES.indexOf(selectedAppType)
            selectedAppType =
                AppManager.TYPES[(index + 1) % AppManager.TYPES.size]
            typeLabel.text = "Type: $selectedAppType"
        })
        val portInput = EditText(context).styled().apply {
            hint = "Port, e.g. 8081"
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        addView(portInput)
        val commandInput = EditText(context).styled().apply {
            hint = "Start command (blank = default for type; required for Manual)"
            setSingleLine(true)
        }
        addView(commandInput)
        val envInput = EditText(context).styled().apply {
            hint = "Environment, one KEY=value per line (optional)"
            minLines = 2
            gravity = Gravity.TOP
        }
        addView(envInput)
        addView(actionButton("Create app") {
            val error = AppManager.createApp(
                this@MainActivity,
                nameInput.text.toString().trim().lowercase(),
                selectedAppType,
                portInput.text.toString().toIntOrNull() ?: 0,
                commandInput.text.toString().trim(),
                envInput.text.toString(),
            )
            appsStatus.text = error
                ?: "App created. Install its runtime if needed, then Start."
            refreshApps()
        })
        appsList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        addView(appsList)
        refreshApps()
    }

    private fun installRuntime(runtime: String) {
        if (!RootfsManager.isInstalled(this)) {
            appsStatus.text = "Install Ubuntu first (Settings page)."
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Install $runtime?")
            .setMessage(
                "This downloads packages inside Ubuntu (tens of MB) " +
                    "and can take several minutes on a phone."
            )
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Install") { _, _ ->
                appsStatus.text = "Installing $runtime… keep the app open."
                Thread {
                    val result = UbuntuRunner.run(
                        applicationContext,
                        listOf("/bin/sh", "-c", AppManager.installCommand(runtime)),
                        timeoutSeconds = 1_800,
                    )
                    runOnUiThread {
                        appsStatus.text = if (result.exitCode == 0) {
                            "$runtime installed."
                        } else {
                            "$runtime install failed (exit ${result.exitCode}).\n" +
                                result.output.takeLast(1_500)
                        }
                    }
                }.apply { isDaemon = true; start() }
            }
            .show()
    }

    private fun refreshApps() {
        if (!::appsList.isInitialized) return
        appsList.removeAllViews()
        val apps = AppManager.listApps(this)
        if (apps.isEmpty()) {
            appsList.addView(emptyState(
                "No apps yet. Install a runtime above, then create " +
                    "an app with its own folder and port."
            ))
            return
        }
        apps.forEach { app ->
            val running = AppManager.isRunning(app.name)
            val row = rowCard(
                title = app.name,
                pillText = if (running) "● Running" else "○ Stopped",
                pillOk = running,
                supporting = "${app.type} · port ${app.port}\n" +
                    "${AppManager.guestDir(app)}\n" +
                    WebServer.addressLines(app.port),
                monoSupporting = true,
            )
            row.addView(buttonRow(
                compactButton("Start", ButtonKind.PRIMARY) {
                    appsStatus.text = AppManager.startApp(this@MainActivity, app)
                    refreshApps()
                },
                compactButton("Stop", ButtonKind.DANGER) {
                    appsStatus.text = AppManager.stopApp(app.name)
                    refreshApps()
                },
            ))
            row.addView(buttonRow(
                compactButton("Log") {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("${app.name} log")
                        .setMessage(
                            AppManager.log(app.name).ifBlank { "(no log yet)" }
                        )
                        .setPositiveButton("Close", null)
                        .show()
                },
                compactButton("Delete", ButtonKind.DANGER) {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Delete app ${app.name}?")
                        .setMessage(
                            "Stops the app and removes it from the list. " +
                                "Its folder ${AppManager.guestDir(app)} stays " +
                                "until you delete it in Files."
                        )
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Delete") { _, _ ->
                            AppManager.deleteApp(this@MainActivity, app.name)
                            refreshApps()
                        }
                        .show()
                },
            ))
            appsList.addView(row)
        }
    }



    private fun filesCard(): View = card("Files") {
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
                        refreshSites()
                        refreshApps()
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
    ) {
        if (!RootfsManager.isInstalled(this)) {
            status.text = "Install Ubuntu first (Settings page)."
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
            }
        }.apply { isDaemon = true; start() }
    }


    private fun databasesCard(): View = card("Databases") {
        addView(mutedText(
            "SQLite is ready with PHP/Python. MariaDB and PostgreSQL " +
                "install on demand (large downloads, more RAM). Running " +
                "MariaDB and PostgreSQL together on a small phone can " +
                "make it slow or hot; start only what you need. " +
                "Databases listen on this phone only by default."
        ))
        dbStatus = mutedText("")
        addView(dbStatus)
        addView(sectionTitle("Database name and password"))
        val nameInput = EditText(context).styled().apply {
            hint = "Database / user name, e.g. myapp"
            setSingleLine(true)
        }
        addView(nameInput)
        val passInput = EditText(context).styled().apply {
            hint = "Password for the new database user"
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        addView(passInput)
        fun dbName(): String =
            nameInput.text.toString().trim().lowercase()
                .filter { it.isLetterOrDigit() || it == '_' }
        addView(sectionTitle("SQLite"))
        addView(actionButton("Create SQLite database") {
            val name = dbName()
            if (name.isEmpty()) {
                dbStatus.text = "Enter a database name first."
            } else {
                runUbuntuLong(
                    "Create SQLite database",
                    "mkdir -p /root/databases && python3 -c \"import sqlite3; " +
                        "sqlite3.connect('/root/databases/$name.db').close(); " +
                        "print('created /root/databases/$name.db')\" " +
                        "|| php -r \"new SQLite3('/root/databases/$name.db'); " +
                        "echo 'created';\"",
                    dbStatus, timeoutSeconds = 120,
                )
            }
        })
        addView(sectionTitle("MariaDB"))
        addView(actionButton("Install MariaDB") {
            runUbuntuLong(
                "Install MariaDB",
                "apt-get update && DEBIAN_FRONTEND=noninteractive " +
                    "apt-get install -y mariadb-server && " +
                    "mkdir -p /run/mysqld && chown mysql:mysql /run/mysqld && " +
                    "echo MariaDB installed",
                dbStatus,
            )
        })
        addView(actionButton("Start MariaDB") {
            runUbuntuLong(
                "Start MariaDB",
                "mkdir -p /run/mysqld && chown mysql:mysql /run/mysqld; " +
                    "(mysqld_safe --user=mysql >/root/mariadb.log 2>&1 &) ; " +
                    "sleep 5; mysqladmin ping || tail -20 /root/mariadb.log",
                dbStatus, timeoutSeconds = 180,
            )
        })
        addView(actionButton("Stop MariaDB") {
            runUbuntuLong("Stop MariaDB", "mysqladmin shutdown; echo stopped",
                dbStatus, timeoutSeconds = 120)
        })
        addView(actionButton("Create MariaDB database + user") {
            val name = dbName()
            val pass = passInput.text.toString().replace("'", "")
            if (name.isEmpty() || pass.isEmpty()) {
                dbStatus.text = "Enter database name and password."
            } else {
                runUbuntuLong(
                    "Create MariaDB database",
                    "mysql -e \"CREATE DATABASE IF NOT EXISTS $name; " +
                        "CREATE USER IF NOT EXISTS '$name'@'localhost' " +
                        "IDENTIFIED BY '$pass'; GRANT ALL ON $name.* TO " +
                        "'$name'@'localhost'; FLUSH PRIVILEGES;\" && echo created",
                    dbStatus, timeoutSeconds = 120,
                )
            }
        })
        addView(actionButton("Export MariaDB database") {
            val name = dbName()
            runUbuntuLong(
                "Export MariaDB",
                "mkdir -p /root/backups && mysqldump $name " +
                    "> /root/backups/$name.sql && ls -lh /root/backups/$name.sql",
                dbStatus, timeoutSeconds = 300,
            )
        })
        addView(actionButton("Import MariaDB database") {
            val name = dbName()
            runUbuntuLong(
                "Import MariaDB",
                "mysql $name < /root/backups/$name.sql && echo imported",
                dbStatus, timeoutSeconds = 300,
            )
        })
        addView(sectionTitle("PostgreSQL"))
        addView(actionButton("Install PostgreSQL") {
            runUbuntuLong(
                "Install PostgreSQL",
                "apt-get update && DEBIAN_FRONTEND=noninteractive " +
                    "apt-get install -y postgresql && echo PostgreSQL installed",
                dbStatus,
            )
        })
        addView(actionButton("Start PostgreSQL") {
            runUbuntuLong(
                "Start PostgreSQL",
                "su postgres -c '/usr/lib/postgresql/*/bin/pg_ctl " +
                    "-D /etc/postgresql/*/main -l /tmp/postgres.log start' " +
                    "|| service postgresql start || tail -20 /tmp/postgres.log",
                dbStatus, timeoutSeconds = 180,
            )
        })
        addView(actionButton("Stop PostgreSQL") {
            runUbuntuLong(
                "Stop PostgreSQL",
                "su postgres -c '/usr/lib/postgresql/*/bin/pg_ctl " +
                    "-D /etc/postgresql/*/main stop' || service postgresql stop; echo stopped",
                dbStatus, timeoutSeconds = 120,
            )
        })
        addView(actionButton("Create PostgreSQL database + user") {
            val name = dbName()
            val pass = passInput.text.toString().replace("'", "")
            if (name.isEmpty() || pass.isEmpty()) {
                dbStatus.text = "Enter database name and password."
            } else {
                runUbuntuLong(
                    "Create PostgreSQL database",
                    "su postgres -c \"psql -c \\\"CREATE USER $name " +
                        "WITH PASSWORD '$pass';\\\" -c \\\"CREATE DATABASE " +
                        "$name OWNER $name;\\\"\" && echo created",
                    dbStatus, timeoutSeconds = 120,
                )
            }
        })
        addView(actionButton("Export PostgreSQL database") {
            val name = dbName()
            runUbuntuLong(
                "Export PostgreSQL",
                "mkdir -p /root/backups && su postgres -c " +
                    "\"pg_dump $name\" > /root/backups/$name-pg.sql && " +
                    "ls -lh /root/backups/$name-pg.sql",
                dbStatus, timeoutSeconds = 300,
            )
        })
        addView(actionButton("Import PostgreSQL database") {
            val name = dbName()
            runUbuntuLong(
                "Import PostgreSQL",
                "su postgres -c \"psql $name\" < /root/backups/$name-pg.sql " +
                    "&& echo imported",
                dbStatus, timeoutSeconds = 300,
            )
        })
        addView(mutedText(
            "Exports land in /root/backups inside Ubuntu; download " +
                "them from the Files page. Put an import file at the " +
                "same path first."
        ))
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

    private fun settingsCard(): View = card("Settings") {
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

        refreshSites()
        supervisorBody.text = supervisorLines()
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
        setPill(ubuntuStatus, "● Downloading…", null)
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
                            ubuntuBody.text =
                                "Downloading Ubuntu… $pct% " +
                                    "(${progress.done / 1_000_000} of " +
                                    "${progress.total / 1_000_000} MB)"
                        }
                        RootfsManager.Progress.Verifying -> {
                            ubuntuBody.text = "Verifying checksum…"
                        }
                        is RootfsManager.Progress.Extracting -> {
                            ubuntuProgress.progress = 100
                            ubuntuBody.text =
                                "Extracting Ubuntu… ${progress.entries} entries"
                        }
                        RootfsManager.Progress.Done -> {
                            ubuntuBusy = false
                            ubuntuProgress.visibility = View.GONE
                            lastUbuntuLog = "Ubuntu install finished and checksum verified."
                            refresh()
                        }
                        is RootfsManager.Progress.Failed -> {
                            ubuntuBusy = false
                            ubuntuProgress.visibility = View.GONE
                            setPill(ubuntuStatus, "● Install failed", false)
                            ubuntuBody.text = progress.message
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
                refresh()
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
        get() = (resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    private val cBg get() = if (darkMode) 0xFF0C1512.toInt() else 0xFFF7F8F7.toInt()
    private val cSurface get() = if (darkMode) 0xFF15231D.toInt() else Color.WHITE
    private val cSurfaceVariant
        get() = if (darkMode) 0xFF1E2F27.toInt() else 0xFFEEF3F0.toInt()
    private val cOutline get() = if (darkMode) 0xFF2C4036.toInt() else 0xFFD8E0DA.toInt()
    private val cText get() = if (darkMode) 0xFFE8F0EB.toInt() else 0xFF14201A.toInt()
    private val cMuted get() = if (darkMode) 0xFF9DB3A7.toInt() else 0xFF5A6B61.toInt()
    private val cPrimary get() = 0xFF0E7A5F.toInt()
    private val cAccentText
        get() = if (darkMode) 0xFF4CC29A.toInt() else 0xFF0B6B52.toInt()
    private val cSuccess get() = cAccentText
    private val cSuccessTint
        get() = if (darkMode) 0xFF173A2C.toInt() else 0xFFE2F1EA.toInt()
    private val cWarning
        get() = if (darkMode) 0xFFF0A35E.toInt() else 0xFFB34700.toInt()
    private val cWarningTint
        get() = if (darkMode) 0xFF3A2A17.toInt() else 0xFFFBEEDD.toInt()
    private val cDanger
        get() = if (darkMode) 0xFFF28B82.toInt() else 0xFFB3261E.toInt()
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
            background = rounded(cSurface, 20, cOutline)
            elevation = dp(1).toFloat()
            setPadding(dp(20), dp(18), dp(20), dp(18))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(14) }
            addView(TextView(context).apply {
                text = title
                textSize = 18f
                typeface = Typeface.DEFAULT_BOLD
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
        this.text = text
        textSize = 15f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(cText)
        setPadding(0, dp(14), 0, dp(4))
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

    private fun statusPill(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 13f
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
            fill, 12,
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
        background = rounded(cSurface, 12, cOutline)
        setPadding(dp(14), dp(12), dp(14), dp(12))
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
        val COLOR_DEEP: Int = Color.rgb(0x0B, 0x3D, 0x2E)
    }
}
