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

## Status: MVP build (feature-complete pass, on-device testing pending)

DroidHost now contains the full MVP feature set: dashboard,
static websites, PHP/WordPress/Node.js/Python/manual apps, Ubuntu
terminal, file manager, SQLite/MariaDB/PostgreSQL, LAN + Cloudflare
Tunnel + port-forwarding guidance, SSH key login, local
backup/restore, supervisor with auto-restart and boot recovery.
Ubuntu ARM64 runs through PRoot without root. Full on-device
testing of every feature is the next step.
and after a restart?

What exists now:

- Android app shell (Kotlin): device info screen (model, Android/API,
  ABI, RAM, storage, battery and temperature when available,
  battery-optimization status).
- Foreground service skeleton with notification and Stop action,
  plus a boot receiver for autostart after restart. It does not serve
  any website yet and opens nothing to the internet.
- Rust core library (`rust/droidhost-core`) compiled for arm64-v8a
  and called from Kotlin over a small JNI boundary (version and
  health check). Supervisor, rootfs, process, and log logic will
  live in Rust; Kotlin owns UI, notifications, permissions, and
  Android lifecycle.
- PRoot probe: PRoot and its loader are built from pinned,
  checksum-verified source in GitHub Actions
  (`scripts/build-proot-android.sh`) and bundled as
  `libproot.so` / `libproot-loader.so`. The dashboard runs
  `proot --version` from the native library directory and shows the
  result. License audit: [docs/PROOT-AUDIT.md](docs/PROOT-AUDIT.md),
  notices: [docs/THIRD-PARTY.md](docs/THIRD-PARTY.md).

What does not exist yet: Ubuntu rootfs download/extraction, web
server, websites, databases, terminal/SSH, tunnel, backup, and
monitoring. Those follow the Stage 0 proof sequence.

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
