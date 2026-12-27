//! P4.4 approved decode crate scaffold.
//! Kotlin uses Android 16 MediaStore and ExifInterface in the first implementation.

pub const MAX_DECODE_PIXELS: u64 = 64 * 1024 * 1024;

pub fn within_decode_limit(width: u32, height: u32) -> bool {
    u64::from(width).saturating_mul(u64::from(height)) <= MAX_DECODE_PIXELS
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test] fn accepts_normal_image() { assert!(within_decode_limit(4000, 3000)); }
    #[test] fn rejects_oversized_image() { assert!(!within_decode_limit(12000, 12000)); }
}
