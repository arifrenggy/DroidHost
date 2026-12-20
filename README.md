<p align="center">
  <img src="docs/assets/logo.svg" width="112" alt="DroidHost logo">
</p>

<h1 align="center">DroidHost</h1>

<p align="center">
  Turn an unused Android phone into a free, open-source home server.
</p>

<p align="center">
  <a href="https://github.com/arifrenggy/DroidHost/actions/workflows/android.yml"><img src="https://github.com/arifrenggy/DroidHost/actions/workflows/android.yml/badge.svg" alt="Android build status"></a>
  <img src="https://img.shields.io/badge/license-GPL--3.0-0E7A5F" alt="License: GPL-3.0">
  <img src="https://img.shields.io/badge/Android-8.0%2B-0B3D2E" alt="Android 8.0 or newer">
  <img src="https://img.shields.io/badge/architecture-ARM64-0B3D2E" alt="ARM64">
  <img src="https://img.shields.io/badge/version-0.7.0--mvp-FFC24B" alt="Version 0.7.0-mvp">
</p>

**Railway experience, but on your own Android phone.** Projects made
of services, one-click templates, deployments with history, logs,
variables, domains, metrics, and database connection strings — the
workflow feels like a modern cloud platform, except the server is
the phone in your drawer and it costs nothing.

DroidHost runs a real Ubuntu user environment on an Android phone —
without root — and serves websites and small services from it. Point a
browser on your home network at the phone, or reach it from outside
through your own Cloudflare Tunnel or router port forwarding.

It is a home server, not a VPS and not a cloud: there are no
regions, no scaling, and no teams, because there is one phone.
Android can still kill background work, and DroidHost says so
honestly instead of promising uptime it cannot control. Everything is free. The project is
funded by donations only, with no locked features, no account, and no
paid tier.

## Status

Version **0.7.0-mvp** is a live-Railway-dashboard UI/feature pass (read-only study of Arif's own account, clean-room) on top of the ServerSaku-inspired ops experience (clean-room adaptation of public behavior; original DroidHost code and branding — see `docs/RAILWAY-LIVE-GAP.md` for the gap analysis and what was honestly left out). It follows Railway's hierarchy on a phone:
bottom navigation is top-level only — **Projects** (workspace),
**Canvas** (production environment, service tiles linked to their
databases, ＋ New), **Terminal**, **Database**, **Pengaturan** — and
each service opens detail tabs (Deployments, Logs, Metrics,
Variables, Domains, Settings) like Railway's service panel. Ubuntu
as the foundation: first open greets you with the Ubuntu install, and
after that PRoot runs in the background automatically whenever the
app opens. Read this before installing:

- **Proven on a real phone** (Redmi 12C, Android 13, ARM64): PRoot
  runs, Ubuntu 24.04.5 ARM64 installs, and the local web server answers
  on the home network, including supervisor health checks.
- **Built and green in GitHub Actions, phone testing pending:** the
  Railway-style structure, website projects with Start/Stop/Pause/Log,
  the full-screen terminal with shortcut bar, the database list, and
  the other MVP features (network tools, backup). They compile and
  pass CI, but they have not yet been exercised end to end on a
  device, so do not call them stable yet.
- Screenshots will be added after that on-device testing, so they show
  the real app rather than a mockup.

## Features

| Area | What it does | Status |
| --- | --- | --- |
| Welcome / Ubuntu | First open installs Ubuntu (the foundation, checksum verified); afterwards PRoot runs in the background automatically on every app open | Ubuntu install proven on Redmi 12C; auto-start pending phone test |
| Projects | Workspace overview, server and phone status, install choices for PHP, Node.js, Python, SQLite, MariaDB and PostgreSQL, shared variables. A **Search** command palette in the top bar (Ctrl/⌘+K or `/` on a hardware keyboard) jumps to any service, database, page, or action | Built, phone test pending |
| Canvas | Dotted-grid project canvas: service tiles (icon, status pill, domain/port, live RAM, memory sparkline) with drawn connection lines to linked databases; tap a tile to open its detail. ＋ New menu and a template gallery (Static, Python, PHP, plus multi-service stacks WordPress+MariaDB, PHP+SQLite, Node.js+PostgreSQL that create service + database + `DATABASE_URL` reference together). Service detail tabs: Deployments (timeline with status, trigger, relative time; staged changes with Deploy/Discard), Logs, Metrics (locally sampled history graphs for memory, CPU rate, and volume — sampled only while the app runs, gaps are real), Variables (row editor, masked values with reveal, sealed write-only values excluded from config export, database reference picker), Domains (copy/open address rows, inline local-domain editor), Settings | Built, phone test pending |
| Usage overview | Running/paused services, databases, deployments recorded, Ubuntu session state | Built, phone test pending |
| Terminal | Full-screen Ubuntu terminal with a Termux-style shortcut bar (ESC, TAB, CTRL+C/D/Z, arrows, history); one persistent shell, so `cd` and variables carry between commands | Built, phone test pending |
| Database | Database service cards with type, user, port, copyable connection string, start/stop, import/export and delete | Built, phone test pending |
| Pengaturan | Network (LAN, public-IP/CGNAT check, port-forwarding and DDNS guidance, Cloudflare Tunnel with your own token, SSH key login on port 2222 LAN-only), local ZIP backup/restore, settings and diagnostics | Built, phone test pending |
| Shared variables, cron, activity, config | Project-wide shared variables; scheduled jobs (minimum 5 minutes, run while the foreground service lives); activity log; export/import project config as JSON (no files or passwords) | Built, phone test pending |
| Ops experience | First-run orientation (3 pages, skippable, reopenable in Pengaturan > Help), labelled demo/fictional data mode, actionable alerts (Restart / View log / Snooze), architecture map with reliability audit, app store package catalog, app control center, WordPress toolkit guidance, playbooks, phone doctor score, disk rescue scan/clean, backup center, audit log of risky actions, AES-256-GCM encrypted config export/import, home-screen widget, Quick Settings tile, light/dark/system themes, Bahasa Indonesia/English toggle | Built, phone test pending |
| Supervisor | Health check every 45 seconds, bounded auto-restart, persistent log, boot recovery only if the server was running before the restart | Proven for the web server |

First launch asks only for the permissions the server genuinely needs
(notifications, ignore battery optimization) and explains each one.
Technical diagnostics live in **Pengaturan**, out of the way of
normal use.

## Requirements

- Android 8.0 (API 26) or newer
- ARM64 (`arm64-v8a`) device — other architectures are not supported yet
- No root required
- A few hundred MB of free storage for Ubuntu, plus whatever your
  sites, apps and databases need; runtime and database installs
  download tens of MB more, so use Wi-Fi for first setup

## Install

There is no stable release yet. Two ways to try the current build:

1. **GitHub Actions artifact:** open the latest green run of the
   [Android workflow](https://github.com/arifrenggy/DroidHost/actions/workflows/android.yml)
   and download the `droidhost-stage0-debug-apk` artifact (GitHub login
   required). It is a debug build, signed with the debug key.
2. **Build it yourself** (below) and install the APK.

Then open DroidHost. The welcome screen installs Ubuntu first —
nothing downloads until you tap that button, and the Ubuntu image
checksum is verified before extraction. After that, Ubuntu starts by
itself in the background whenever you open the app.

## Build from source

You need JDK 17, the Android SDK (platform 35, build-tools 35), the
Android NDK, and Rust with the `aarch64-linux-android` target. CI does
exactly this in [`.github/workflows/android.yml`](.github/workflows/android.yml).

```sh
rustup target add aarch64-linux-android
./scripts/build-rust-android.sh    # Rust core -> libdroidhost_core.so
./scripts/build-proot-android.sh   # PRoot + loader, pinned and checksum-verified
./gradlew :app:assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.
Rust core tests run with `cargo test` in `rust/droidhost-core`.

## Architecture

| Layer | Responsibility |
| --- | --- |
| Kotlin (`app/src/main/java/site/arifrenggy/droidhost`) | Interface, foreground service, notifications, permissions, boot recovery, file picker |
| Rust core (`rust/droidhost-core`) | Supervisor policy, rootfs, process and log logic |
| PRoot + loader | Runs the Ubuntu userland without root; built from pinned, checksum-verified source by `scripts/build-proot-android.sh` and bundled as `libproot.so` / `libproot-loader.so` |
| Ubuntu 24.04 ARM64 | Downloaded from Canonical on first setup, checksum-verified, extracted into app storage |

The interface is programmatic Android Views (no Compose), organized as
Dashboard, Websites, Terminal, Files, and More (Databases, Network,
Settings) in a bottom navigation bar, with a light warm-neutral theme
and a green-charcoal dark theme from the logo palette.

## Security and honest limits

- **Local by default.** The web server listens on your home network.
  Nothing is open to the internet until you set up a tunnel or port
  forwarding yourself.
- **SSH** is key-login only, password login off, LAN only, port 2222.
  Never port-forward SSH or database ports; forward website ports only.
- **Cloudflare Tunnel** uses a token from your own Cloudflare account,
  stored only on the phone and never written to logs.
- **Android can still kill the server** on some phones (battery
  savers, OEM autostart rules — Xiaomi needs Autostart allowed). The
  supervisor log records what happened; DroidHost does not promise it
  can never happen. A server you stopped on purpose stays off.
- **WordPress setup is guided, not one-click**, because it needs a
  database first.
- **PHP/Node/Python/manual apps are not supervised yet** the way the
  main web server is; they stop if Android kills the app.
- **MariaDB and PostgreSQL can be heavy** on low-end phones (RAM,
  heat). Start only what you need; SQLite is the light default.
- **Indonesian translation is partial:** the language toggle and some
  explanations exist; most of the interface is still English.
- **Updates are manual.** DroidHost never installs an update without
  your approval. Back up before updating.
- Crash reports are opt-in, ask first, and never include your files or
  domains. There is no account and no analytics.

## Roadmap

Planned, in rough order — no dates promised:

1. Full on-device test pass of every MVP feature and the redesigned UI
2. Supervision for PHP/Node/Python/manual apps, like the web server
3. Smoother WordPress setup once databases are proven on-device
4. Complete Indonesian translation
5. Signed releases on GitHub, then F-Droid
6. Optional account later, only for encrypted backup and remote
   monitoring — local use stays account-free and fully free

## Contributing

Issues and pull requests are welcome. A few ground rules that keep the
project trustworthy:

- Keep status claims honest: distinguish "proven on a device" from
  "compiles in CI" in code, UI text, and docs.
- Never present stale or unknown state as current or safe.
- No locked or paid features; DroidHost stays free and donation-funded.
- Build with the steps above and make sure the Android workflow passes.

## Donations

DroidHost is free for everyone, with every feature unlocked. If it
saves an old phone from a drawer, donations are how the project is
funded — a donation channel will be linked here once one is set up.
Donating never unlocks anything; there is nothing to unlock.

## License and third-party notices

DroidHost is free software under the GNU General Public License
version 3. See [LICENSE](LICENSE).

Third-party components keep their own licenses: PRoot
(GPL-2.0-or-later, distributed here under GPL-3.0 terms), talloc
(LGPL-3.0-or-later), and Rust crates (MIT/Apache-2.0 family). Details
and pinned sources: [docs/THIRD-PARTY.md](docs/THIRD-PARTY.md) and the
PRoot license audit in [docs/PROOT-AUDIT.md](docs/PROOT-AUDIT.md).
