<p align="center"><img src="docs/assets/logo.svg" width="96" alt="DroidHost logo"></p>

# DroidHost

Turn an old Android phone into a free, open-source home server with
Ubuntu, websites, databases, terminal, SSH, and live monitoring.

DroidHost is a home server, not a VPS. It runs a Linux user
environment (Ubuntu through PRoot) on Android without root, so an
unused phone can host small websites and services on your home
network, through a tunnel, or through port forwarding. Everything is
free; the project is funded by donations only, with no locked
features.

## Status: MVP build, on-device testing pending

Version 0.2.0-mvp contains the first full feature pass. PRoot,
Ubuntu 24.04.5 ARM64, and the local web server have already run on a
Redmi 12C. The newer features below are built and pass GitHub
Actions, but they still need testing on a real phone before anyone
should call them stable.

What is in the app:

- Seven pages: Dashboard, Websites, Terminal, Files, Databases,
  Network, and Settings. First launch asks only for the permissions
  the server needs, and explains each one.
- Static websites, plus PHP, WordPress, Node.js, Python, and manual
  HTTP apps. Runtimes install on demand inside Ubuntu; each app gets
  its own folder, port, environment variables, start command, and log.
- An Ubuntu terminal and a file manager for the Ubuntu filesystem,
  with upload, download, rename, delete, and ZIP extraction.
- SQLite, MariaDB, and PostgreSQL management, including database and
  user creation and SQL import/export. MariaDB and PostgreSQL can be
  heavy on low-end phones.
- LAN addresses, public-IP and CGNAT checks, port-forwarding and
  DDNS guidance, Cloudflare Tunnel with the user's own token, and
  SSH key login on port 2222 over the local network.
- A supervisor that checks the web server every 45 seconds, restarts
  it a limited number of times after an unexpected death, keeps a
  persistent log, and restores it after a phone restart only when it
  was running before. A server the user stopped on purpose stays off.
- Local ZIP backup and restore for websites, apps, and database
  exports.

Known limits in this build:

- WordPress setup is guided, not one-click, because it needs a
  database first.
- PHP, Node.js, Python, and manual apps are not supervised yet the
  way the main web server is; they stop if Android kills the app.
- The Indonesian translation covers the toggle and explanations;
  most of the interface is still in English.
- Android can still kill background processes on some phones.
  DroidHost reports what happened instead of promising it never will.

Kotlin owns the interface, foreground service, notifications,
permissions, and boot recovery. The Rust core in
`rust/droidhost-core` holds supervisor policy, rootfs, process, and
log logic. PRoot and its loader are built from pinned,
checksum-verified source in GitHub Actions
(`scripts/build-proot-android.sh`) and bundled as `libproot.so` and
`libproot-loader.so`. License audit:
[docs/PROOT-AUDIT.md](docs/PROOT-AUDIT.md), notices:
[docs/THIRD-PARTY.md](docs/THIRD-PARTY.md).

## Requirements

- Android 8.0 (API 26) or newer, ARM64 (`arm64-v8a`) only.
- No root required.

## Build

You need JDK 17, the Android SDK (platform 35, build-tools 35), the
Android NDK, and Rust with the `aarch64-linux-android` target.

```sh
rustup target add aarch64-linux-android
./scripts/build-rust-android.sh   # builds libdroidhost_core.so into jniLibs
./gradlew :app:assembleDebug
```

The debug APK is written to
`app/build/outputs/apk/debug/app-debug.apk`.

## License

DroidHost is free software under the GNU General Public License
version 3. See [LICENSE](LICENSE). Third-party components keep their
own licenses; PRoot's license status is tracked in
[docs/PROOT-AUDIT.md](docs/PROOT-AUDIT.md) before any binary is
bundled.
