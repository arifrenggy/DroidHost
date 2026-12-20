//! Ubuntu rootfs state for Stage 0.
//!
//! Download, checksum verification, and safe extraction arrive in
//! Stage 0 steps 0.3-0.5. Until then the only honest state is
//! "not installed".

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum RootfsState {
    NotInstalled,
}

impl RootfsState {
    pub fn describe(&self) -> &'static str {
        match self {
            RootfsState::NotInstalled => "not installed",
        }
    }
}
