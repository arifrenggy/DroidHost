# Third-party components

DroidHost itself is GPL-3.0-only (see ../LICENSE). The APK also
contains these components, built from pinned sources by
`scripts/build-proot-android.sh` and `scripts/build-rust-android.sh`:

## PRoot

- Source: https://github.com/termux/proot, tag `v5.1.107.105`
  (zip SHA-256 `d41ccba799f2998b19f13b89cf1bcc756cdd1f264f8d74f41fbf6bcf77990971`)
- License: GPL-2.0-or-later. The README declares
  `SPDX-License-Identifier: GPL-2.0-or-later`, and source headers
  (for example `src/cli/proot.c`, Copyright STMicroelectronics) say
  "either version 2 of the License, or (at your option) any later
  version". It is therefore distributed here under GPL-3.0 terms
  together with DroidHost. The GPL-2.0 text ships in the PRoot
  source archive as `COPYING`.
- Shipped as `libproot.so` and `libproot-loader.so` in the APK's
  `lib/arm64-v8a/` directory so Android extracts them to the native
  library directory, where execution is allowed.

## talloc

- Source: https://www.samba.org/ftp/talloc/talloc-2.4.2.tar.gz
  (SHA-256 `85ecf9e465e20f98f9950a52e9a411e14320bc555fa257d87697b7e7a9b1d8a6`)
- License: LGPL-3.0-or-later (see the header of `talloc.h`).
  Statically linked into `libproot.so`; the combined work is
  distributed under GPL-3.0 with full corresponding source
  available from the links above and this repository.

## Rust crates

- `jni` 0.21 and its transitive dependencies, as pinned in
  `rust/droidhost-core/Cargo.lock` (MIT/Apache-2.0 family licenses;
  see each crate's license files in the Cargo registry sources).
