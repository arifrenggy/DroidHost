//! Process supervisor policy for Stage 0 steps 0.6-0.8.
//!
//! The Kotlin foreground service owns Android lifecycle and actually
//! spawns/checks processes. This module owns the restart policy so it
//! is testable without a phone: bounded attempts with backoff. A
//! supervisor that restarts forever hides the real failure and drains
//! the battery, so after [`MAX_RESTART_ATTEMPTS`] it gives up and the
//! dashboard must say so honestly.

/// How often the service health-checks the web server, in seconds.
/// Within the Stage 0 plan's 30-60 second window.
pub const HEALTH_CHECK_INTERVAL_SECONDS: u64 = 45;

/// Maximum automatic restarts for one death incident before giving up.
pub const MAX_RESTART_ATTEMPTS: u32 = 5;

/// Delay before restart attempt `attempt` (1-based), or `None` when
/// the attempt budget is exhausted and no further restart is allowed.
pub fn restart_delay_seconds(attempt: u32) -> Option<u64> {
    match attempt {
        1 => Some(10),
        2 => Some(30),
        3 => Some(60),
        4 => Some(120),
        5 => Some(300),
        _ => None,
    }
}

#[derive(Debug, Default)]
pub struct Supervisor {
    supervised: usize,
}

impl Supervisor {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn state(&self) -> &'static str {
        if self.supervised == 0 {
            "idle (nothing supervised yet)"
        } else {
            "running"
        }
    }

    pub fn supervised_count(&self) -> usize {
        self.supervised
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn restart_backoff_grows_then_stops() {
        assert_eq!(restart_delay_seconds(1), Some(10));
        assert_eq!(restart_delay_seconds(2), Some(30));
        assert_eq!(restart_delay_seconds(MAX_RESTART_ATTEMPTS), Some(300));
        assert_eq!(restart_delay_seconds(MAX_RESTART_ATTEMPTS + 1), None);
        assert_eq!(restart_delay_seconds(0), None);
        assert_eq!(restart_delay_seconds(u32::MAX), None);
    }

    #[test]
    fn health_check_interval_is_within_stage0_window() {
        assert!((30..=60).contains(&HEALTH_CHECK_INTERVAL_SECONDS));
    }
}
