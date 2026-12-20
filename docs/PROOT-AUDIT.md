# PRoot audit — Stage 0 step 0.2 status

Date: 2026-12-20

## What this build contains

The Stage 0 app includes a PRoot probe screen. The probe looks for
`libproot.so` and `libproot-loader.so` in the app's native library
directory and, when present, runs `libproot.so --version` with
`PROOT_LOADER` and `PROOT_TMP_DIR` set, showing the exit code and
output in the app log.

**This build does not bundle a PRoot binary yet.** The probe honestly
reports "not bundled" instead of faking a result.

## Why the binary is not bundled yet

During the first audit pass, the Termux PRoot fork
(github.com/termux/proot, commit
`313522956f1b189a231ae26e06b345c323eb8f44`) was cloned for inspection.
The build environment's security check flagged that cloned content
with an execution-risk warning and blocked building, running, or
copying it until a human explicitly approves processing that source.
The clone was deleted and nothing from it was built, copied, or run.

A plain-text look at the license file before deletion showed the
GNU GPL version 2 text with STMicroelectronics copyright notices
(PRoot's original author). Whether the applicable grant is
GPL-2.0-only or GPL-2.0-or-later was **not** established from source
headers, so GPLv3 compatibility is not yet confirmed. That matters:
GPL-2.0-only code cannot be combined into a GPLv3 work, while
GPL-2.0-or-later code can.

## Exact next step

1. Arif explicitly approves processing/building the PRoot source
   despite the execution-risk flag, or picks another auditable source
   route (for example the upstream PRoot project) that passes checks.
2. Verify from authoritative license notices whether PRoot and its
   loader are GPL-2.0-only or GPL-2.0-or-later, and record the
   corresponding-source and notice obligations.
3. Build PRoot + loader for ARM64 with the Android NDK, reproducibly,
   pinned to a recorded commit.
4. Ship them as `app/src/main/jniLibs/arm64-v8a/libproot.so` and
   `libproot-loader.so` (legacy packaging extracts them to
   `nativeLibraryDir`, where modern Android allows execution), with
   license notices included in the repo and app.
5. Run the probe on the Redmi 12C and record `proot --version`
   output before moving to the Ubuntu rootfs steps (0.3-0.5).

No `targetSdk` downgrade or other execution workaround will be used
without discussing it with Arif first.
