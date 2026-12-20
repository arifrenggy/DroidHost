//! Process supervisor placeholder for Stage 0.
//!
//! Later this owns starting, watching, restarting, and stopping the
//! PRoot/Ubuntu process tree. Stage 0 supervises nothing and says so.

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
