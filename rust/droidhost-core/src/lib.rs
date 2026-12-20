//! DroidHost server core (Rust).
//!
//! Kotlin owns the Android side: UI, foreground service, notification,
//! boot receiver, permissions, and device info. This crate owns the
//! server side as it grows: process supervision, Ubuntu rootfs handling,
//! and logs. The JNI boundary stays small and explicit.
//!
//! Stage 0 only proves the crate compiles for arm64-v8a, loads in the
//! app, and answers a version/health check. It does not start PRoot,
//! Ubuntu, or any network server yet.

pub mod log;
pub mod process;
pub mod rootfs;
pub mod supervisor;

use jni::objects::{JClass, JString};
use jni::sys::jstring;
use jni::JNIEnv;

/// Core version reported to the Kotlin UI.
pub fn core_version() -> &'static str {
    concat!("droidhost-core ", env!("CARGO_PKG_VERSION"), " (stage0)")
}

/// Honest Stage 0 health summary. Rootfs state is reported by the
/// Ubuntu card; the core does not claim a server is running.
pub fn health_check() -> String {
    let supervisor = supervisor::Supervisor::new();
    format!(
        "ok: core loaded, supervisor state = {}, processes supervised = {}",
        supervisor.state(),
        supervisor.supervised_count(),
    )
}

fn to_jstring(env: &mut JNIEnv, value: &str) -> jstring {
    match env.new_string(value) {
        Ok(text) => text.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

/// JNI: site.arifrenggy.droidhost.NativeCore.nativeVersion()
#[no_mangle]
pub extern "system" fn Java_site_arifrenggy_droidhost_NativeCore_nativeVersion(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    to_jstring(&mut env, core_version())
}

/// JNI: restart delay in seconds for a 1-based attempt, or -1 when
/// the bounded restart budget is exhausted.
#[no_mangle]
pub extern "system" fn Java_site_arifrenggy_droidhost_NativeCore_nativeRestartDelaySeconds(
    _env: JNIEnv,
    _class: JClass,
    attempt: jni::sys::jint,
) -> jni::sys::jlong {
    if attempt < 0 {
        return -1;
    }
    supervisor::restart_delay_seconds(attempt as u32)
        .map(|seconds| seconds as jni::sys::jlong)
        .unwrap_or(-1)
}

/// JNI: site.arifrenggy.droidhost.NativeCore.nativeHealthCheck()
#[no_mangle]
pub extern "system" fn Java_site_arifrenggy_droidhost_NativeCore_nativeHealthCheck(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    to_jstring(&mut env, &health_check())
}

// Keep JString referenced so the JNI surface is explicit about string types.
#[allow(dead_code)]
fn _string_type_anchor(_: JString) {}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn version_names_the_core() {
        assert!(core_version().starts_with("droidhost-core "));
    }

    #[test]
    fn health_check_is_honest_about_stage0() {
        let health = health_check();
        assert!(health.contains("core loaded"));
        assert!(health.contains("processes supervised = 0"));
    }
}
