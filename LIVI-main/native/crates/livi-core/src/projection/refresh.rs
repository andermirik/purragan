// SPDX-License-Identifier: GPL-3.0-or-later
// Android MTK holds one decoded frame until the following access unit arrives.
// Request a redraw only if a gesture has not produced enough frames to advance.
use std::time::Duration;

pub(super) const CHECK_AFTER: Duration = Duration::from_millis(250);
pub(super) const COOLDOWN: Duration = Duration::from_secs(2);

pub(super) fn stalled(start: u32, current: u32, elapsed: Option<Duration>) -> bool {
    current.wrapping_sub(start) < 2 && elapsed.is_none_or(|d| d >= COOLDOWN)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn idle_or_one_pending_frame() {
        assert!(stalled(5, 5, None));
        assert!(stalled(5, 6, Some(COOLDOWN)));
        assert!(!stalled(5, 7, None));
        assert!(!stalled(5, 70, None));
    }
    #[test]
    fn no_burst_on_repeated_swipes_or_counter_wrap() {
        assert!(!stalled(5, 5, Some(CHECK_AFTER)));
        assert!(!stalled(u32::MAX, 1, None));
        assert!(stalled(u32::MAX, 0, None));
    }
}
