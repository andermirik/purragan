// SPDX-License-Identifier: GPL-3.0-or-later
use std::time::Duration;

// Leave room for Bluetooth bring-up and the helper's 10 s START_FRESH window.
const DELAYS: [u64; 3] = [15, 30, 60];

pub(super) struct Recovery {
    pub mac: String,
    attempt: usize,
}

impl Recovery {
    pub fn new(mac: String) -> Self {
        Self { mac, attempt: 0 }
    }

    pub fn next_delay(&mut self) -> Option<Duration> {
        let delay = DELAYS.get(self.attempt)?;
        self.attempt += 1;
        Some(Duration::from_secs(*delay))
    }

    pub fn eligible(&self, idle: bool, targets: &[(String, Option<String>)]) -> bool {
        idle && targets.iter().any(|(mac, _)| mac.eq_ignore_ascii_case(&self.mac))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn bounded_and_spaced() {
        let mut r = Recovery::new("ab".into());
        for delay in [15, 30, 60] {
            assert_eq!(r.next_delay(), Some(Duration::from_secs(delay)));
        }
        assert_eq!(r.next_delay(), None);
        assert_eq!(r.next_delay(), None);
    }
    #[test]
    fn only_the_original_phone_while_idle() {
        let r = Recovery::new("ab".into());
        let targets = [("AB".into(), None)];
        assert!(r.eligible(true, &targets));
        assert!(!r.eligible(false, &targets));
        assert!(!r.eligible(true, &[]));
        assert!(!r.eligible(true, &[("cd".into(), None)]));
    }
}
