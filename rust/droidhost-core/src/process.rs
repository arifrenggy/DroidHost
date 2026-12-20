//! Child-process helpers for the core.
//!
//! Stage 0 starts no child processes from Rust. The PRoot probe in this
//! build runs from Kotlin only to prove the native-library execution
//! path; supervision moves here once PRoot is bundled.

/// Describes a process the supervisor will manage later.
#[derive(Debug, Clone)]
pub struct ManagedProcess {
    pub name: String,
    pub command: Vec<String>,
}

impl ManagedProcess {
    pub fn new(name: impl Into<String>, command: Vec<String>) -> Self {
        Self {
            name: name.into(),
            command,
        }
    }
}
