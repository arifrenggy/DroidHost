//! Log line formatting for the core.
//!
//! Kept dependency-free in Stage 0. Log storage and rotation arrive
//! with the supervisor.

/// Formats one log line with a level tag, e.g. `[info] core loaded`.
pub fn format_line(level: &str, message: &str) -> String {
    format!("[{level}] {message}")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn formats_level_and_message() {
        assert_eq!(format_line("info", "core loaded"), "[info] core loaded");
    }
}
