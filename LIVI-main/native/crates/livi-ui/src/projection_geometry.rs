// SPDX-License-Identifier: GPL-3.0-or-later

/// Map a physical window position into the letterboxed projection content.
pub(crate) fn point(
    [x, y]: [f64; 2],
    [left, top, width, height]: [f64; 4],
    [stream_width, stream_height]: [f64; 2],
) -> Option<(f64, f64)> {
    if ![x, y, left, top, width, height, stream_width, stream_height]
        .iter().all(|v| v.is_finite())
        || width <= 0.0 || height <= 0.0 || stream_width <= 0.0 || stream_height <= 0.0
    {
        return None;
    }
    let pw = width.min(height * stream_width / stream_height);
    let ph = height.min(width * stream_height / stream_width);
    let lx = x - left - (width - pw) / 2.0;
    let ly = y - top - (height - ph) / 2.0;
    ((0.0..=pw).contains(&lx) && (0.0..=ph).contains(&ly))
        .then_some((lx / pw, ly / ph))
}

#[cfg(test)]
mod tests {
    use super::point;
    #[test]
    fn centered_point_with_system_sidebar() {
        assert_eq!(point([1020.0, 360.0], [120.0, 0.0, 1800.0, 720.0], [1800.0,720.0]), Some((0.5,0.5)));
        assert_eq!(point([120.0, 0.0], [120.0, 0.0, 1800.0, 720.0], [1800.0,720.0]), Some((0.0,0.0)));
        assert!(point([119.0, 360.0], [120.0,0.0,1800.0,720.0], [1800.0,720.0]).is_none());
    }
    #[test]
    fn status_bar_and_letterbox() {
        assert_eq!(point([900.0, 377.5], [0.0,35.0,1800.0,685.0], [1800.0,685.0]), Some((0.5,0.5)));
        assert_eq!(point([500.0,400.0], [100.0,100.0,800.0,600.0], [1600.0,900.0]), Some((0.5,0.5)));
        assert!(point([500.0,120.0], [100.0,100.0,800.0,600.0], [1600.0,900.0]).is_none());
    }
    #[test]
    fn invalid_and_fullscreen() {
        assert_eq!(point([960.0,360.0],[0.0,0.0,1920.0,720.0],[1920.0,720.0]),Some((0.5,0.5)));
        assert!(point([0.0,0.0],[0.0,0.0,0.0,720.0],[1920.0,720.0]).is_none());
    }
    #[test]
    fn sidebar_removal_changes_the_coordinate_origin() {
        let before = point([120.0,360.0],[120.0,0.0,1800.0,720.0],[1800.0,720.0]);
        let after = point([120.0,360.0],[0.0,0.0,1920.0,720.0],[1920.0,720.0]);
        assert_eq!(before,Some((0.0,0.5)));
        assert_eq!(after,Some((0.0625,0.5)));
        assert_eq!(point([0.0,360.0],[0.0,0.0,1920.0,720.0],[1920.0,720.0]),Some((0.0,0.5)));
    }
}
