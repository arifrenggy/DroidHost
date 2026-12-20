# PRoot audit — Stage 0 step 0.2 status

Updated: 2026-12-20

## License: verified GPL-2.0-or-later

- Upstream PRoot README declares
  `SPDX-License-Identifier: GPL-2.0-or-later`.
- Source headers in both upstream (`proot-me/proot`) and the Termux
  fork (`termux/proot`), for example `src/cli/proot.c`
  (Copyright STMicroelectronics), grant "either version 2 of the
  License, or (at your option) any later version".
- Conclusion: PRoot can be distributed under GPL-3.0 together with
  DroidHost. Notices and pinned sources are in
  [THIRD-PARTY.md](THIRD-PARTY.md).

## Build route

PRoot is built from pinned source in GitHub Actions, not from a
prebuilt binary and not on the maintainer's local machine:

- `scripts/build-proot-android.sh` downloads termux/proot
  `v5.1.107.105` and talloc `2.4.2`, verifies SHA-256 checksums,
  cross-compiles with the Android NDK for arm64-v8a / API 26, and
  copies the results to `app/src/main/jniLibs/arm64-v8a/` as
  `libproot.so` and `libproot-loader.so`.
- Legacy JNI packaging extracts them to `nativeLibraryDir`, where
  modern Android allows execution. The app sets `PROOT_LOADER` to
  the loader in that directory, so PRoot never needs to extract and
  execute a loader from app data storage.
- The Termux fork is used because it carries Android-specific
  fixes. It is built without `libandroid-shmem` for now; if Ubuntu
  workloads need SysV shared memory emulation, that dependency is
  revisited with its own license check.

## History

The first audit pass cloned the Termux fork locally; the build
environment flagged that content with an execution-risk warning, so
the clone was deleted and nothing from it was built or run. The
license question was then settled by reading the upstream README
and source headers as plain text, and the build moved to GitHub
Actions with pinned, checksum-verified sources.

## Next proof

Install the Actions APK on the Redmi 12C (charged and cool) and
confirm the dashboard PRoot card reports "PRoot runs" with the
version output. Only then move to the Ubuntu rootfs steps (0.3-0.5).
No `targetSdk` downgrade or other execution workaround is used.
