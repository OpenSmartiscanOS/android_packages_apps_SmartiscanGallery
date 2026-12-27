//! Size checks for the optional decoder. Kotlin uses the platform image APIs.

pub const MAX_DECODE_PIXELS: u64 = 64 * 1024 * 1024;

pub fn within_decode_limit(width: u32, height: u32) -> bool {
    width > 0 && height > 0 && u64::from(width) * u64::from(height) <= MAX_DECODE_PIXELS
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn accepts_normal_image() {
        assert!(within_decode_limit(4000, 3000));
    }

    #[test]
    fn rejects_oversized_image() {
        assert!(!within_decode_limit(12000, 12000));
        assert!(!within_decode_limit(u32::MAX, u32::MAX));
    }

    #[test]
    fn checks_exact_limit() {
        assert!(within_decode_limit(8192, 8192));
        assert!(!within_decode_limit(8192, 8193));
    }

    #[test]
    fn rejects_empty_dimensions() {
        assert!(!within_decode_limit(0, 10));
        assert!(!within_decode_limit(10, 0));
    }
}
