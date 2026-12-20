//! Ubuntu rootfs state for Stage 0.
//!
//! The Kotlin side owns download, checksum verification, and safe
//! extraction (Android storage and network APIs); this enum is the
//! shared vocabulary for rootfs state as supervision moves to Rust.

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum RootfsState {
    NotInstalled,
    Downloading,
    Verifying,
    Extracting,
    Installed,
    Failed,
}

impl RootfsState {
    pub fn describe(&self) -> &'static str {
        match self {
            RootfsState::NotInstalled => "not installed",
            RootfsState::Downloading => "downloading",
            RootfsState::Verifying => "verifying checksum",
            RootfsState::Extracting => "extracting",
            RootfsState::Installed => "installed",
            RootfsState::Failed => "install failed",
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn states_describe_plainly() {
        assert_eq!(RootfsState::Installed.describe(), "installed");
        assert_eq!(RootfsState::Verifying.describe(), "verifying checksum");
    }
}
