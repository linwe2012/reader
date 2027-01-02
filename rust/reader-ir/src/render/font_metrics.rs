//! Fast, thread-safe, zero-new-dependency font glyph advance metrics.
//!
//! Provides proportional advance widths tuned to the Android reader font stack
//! (`Noto Serif`, `Roboto`, `Droid Sans Mono`, CJK, and math/symbol fallbacks),
//! plus common Latin kerning pairs and baseline vertical metrics.
//!
//! ## Upgrading to Exact OpenType `hmtx` / `GPOS` Shaping
//! `ttf-parser` (`0.25.1`) and `rustybuzz` (`0.20.1`) are already present in
//! `rust/Cargo.lock` as transitive dependencies of `resvg`/`usvg` (`0.45.1`),
//! though `usvg` only re-exports `fontdb` (`0.23.0`). They are intentionally
//! **not** added as direct dependencies of `reader-ir` here; during Phase 3
//! integration they can be promoted to optional dependencies under the `render`
//! feature to hydrate the same cached lookup path from real `font_database()`
//! OpenType `hmtx` / `GPOS` tables with zero API changes.

use std::collections::HashMap;
use std::sync::{OnceLock, RwLock};

/// Style bucket distinguishing advance widths across weight, slant, and pitch.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default)]
pub struct FontStyleKey {
    pub bold: bool,
    pub italic: bool,
    pub monospace: bool,
}

impl FontStyleKey {
    /// Regular proportional style.
    pub const REGULAR: Self = Self {
        bold: false,
        italic: false,
        monospace: false,
    };

    /// Compact style bucket index in `0..8`.
    #[inline]
    fn bucket(self) -> u8 {
        (u8::from(self.bold)) | (u8::from(self.italic) << 1) | (u8::from(self.monospace) << 2)
    }
}

/// Proportional bold expansion factor (~1.05× for Latin/proportional glyphs).
const BOLD_PROPORTIONAL_MULT: f32 = 1.05;
/// Uniform monospace cell width for non-CJK visible glyphs.
const MONOSPACE_ADVANCE_EM: f32 = 0.60;
/// Tab stop width in monospace mode (`4 × 0.60em`).
const MONOSPACE_TAB_EM: f32 = 2.40;
/// Full-width advance for CJK ideographs, kana, Hangul, full-width forms, and emoji.
const FULL_WIDTH_EM: f32 = 1.00;
/// Half-width advance for half-width Katakana and compatible half-width forms.
const HALF_WIDTH_EM: f32 = 0.50;
/// Baseline ascent fraction (unit-em).
const BASELINE_ASCENT_FRACTION: f32 = 0.80;
/// Baseline descent fraction (unit-em).
const BASELINE_DESCENT_FRACTION: f32 = 0.20;
/// Upper bound on non-ASCII cache entries to keep memory bounded.
const MAX_CACHE_ENTRIES: usize = 8_192;

/// Fast O(1) proportional advance LUT for ASCII bytes `0x00..=0x7F` (in em units).
///
/// Values are derived from `Noto Serif` / `Roboto` average glyph widths with
/// tabular-friendly digits (`0.54em`).
const ASCII_ADVANCES_EM: [f32; 128] = [
    // 0x00..=0x07 (controls)
    0.00, 0.00, 0.00, 0.00, 0.00, 0.00, 0.00, 0.00,
    // 0x08..=0x0F (BS, HT, LF, VT, FF, CR, SO, SI)
    0.00, 1.08, 0.00, 0.00, 0.00, 0.00, 0.00, 0.00,
    // 0x10..=0x17 (controls)
    0.00, 0.00, 0.00, 0.00, 0.00, 0.00, 0.00, 0.00,
    // 0x18..=0x1F (controls)
    0.00, 0.00, 0.00, 0.00, 0.00, 0.00, 0.00, 0.00,
    // 0x20..=0x27: ' '  '!'  '"'  '#'  '$'  '%'  '&'  '\''
    0.27, 0.29, 0.38, 0.62, 0.54, 0.84, 0.68, 0.22,
    // 0x28..=0x2F: '('  ')'  '*'  '+'  ','  '-'  '.'  '/'
    0.33, 0.33, 0.44, 0.56, 0.27, 0.33, 0.27, 0.35,
    // 0x30..=0x37: '0'..'7' (uniform tabular digits)
    0.54, 0.54, 0.54, 0.54, 0.54, 0.54, 0.54, 0.54,
    // 0x38..=0x3F: '8'  '9'  ':'  ';'  '<'  '='  '>'  '?'
    0.54, 0.54, 0.27, 0.27, 0.56, 0.56, 0.56, 0.48,
    // 0x40..=0x47: '@'  'A'  'B'  'C'  'D'  'E'  'F'  'G'
    0.90, 0.66, 0.62, 0.64, 0.69, 0.59, 0.55, 0.71,
    // 0x48..=0x4F: 'H'  'I'  'J'  'K'  'L'  'M'  'N'  'O'
    0.72, 0.33, 0.44, 0.65, 0.55, 0.86, 0.71, 0.72,
    // 0x50..=0x57: 'P'  'Q'  'R'  'S'  'T'  'U'  'V'  'W'
    0.58, 0.72, 0.64, 0.53, 0.60, 0.69, 0.65, 0.89,
    // 0x58..=0x5F: 'X'  'Y'  'Z'  '['  '\'  ']'  '^'  '_'
    0.66, 0.63, 0.59, 0.33, 0.35, 0.33, 0.47, 0.50,
    // 0x60..=0x67: '`'  'a'  'b'  'c'  'd'  'e'  'f'  'g'
    0.30, 0.50, 0.53, 0.47, 0.53, 0.49, 0.32, 0.52,
    // 0x68..=0x6F: 'h'  'i'  'j'  'k'  'l'  'm'  'n'  'o'
    0.54, 0.26, 0.28, 0.51, 0.26, 0.83, 0.54, 0.52,
    // 0x70..=0x77: 'p'  'q'  'r'  's'  't'  'u'  'v'  'w'
    0.53, 0.53, 0.37, 0.43, 0.33, 0.54, 0.50, 0.74,
    // 0x78..=0x7F: 'x'  'y'  'z'  '{'  '|'  '}'  '~'  DEL
    0.50, 0.50, 0.46, 0.33, 0.26, 0.33, 0.56, 0.00,
];

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
struct CharCacheKey {
    ch: char,
    style_bucket: u8,
}

static NON_ASCII_CACHE: OnceLock<RwLock<HashMap<CharCacheKey, f32>>> = OnceLock::new();

#[inline]
fn non_ascii_cache() -> &'static RwLock<HashMap<CharCacheKey, f32>> {
    NON_ASCII_CACHE.get_or_init(|| RwLock::new(HashMap::with_capacity(256)))
}

#[inline]
fn sanitize_font_size(font_size_px: f32) -> f32 {
    if font_size_px.is_finite() && font_size_px > 0.0 {
        font_size_px
    } else {
        0.0
    }
}

/// Returns `true` for ASCII control characters (excluding `\t`), combining marks,
/// zero-width formatters, bidi controls, variation selectors, and tag characters.
#[inline]
fn is_zero_width_or_combining(ch: char) -> bool {
    let cp = ch as u32;
    if cp < 0x80 {
        return (cp < 0x20 && cp != 0x09) || cp == 0x7F;
    }
    matches!(
        cp,
        0x0080..=0x009F       // C1 controls
        | 0x00AD              // Soft hyphen
        | 0x0300..=0x036F     // Combining Diacritical Marks
        | 0x061C              // Arabic letter mark
        | 0x180E              // Mongolian vowel separator
        | 0x1AB0..=0x1AFF     // Combining Diacritical Marks Extended
        | 0x1DC0..=0x1DFF     // Combining Diacritical Marks Supplement
        | 0x200B..=0x200F     // ZWSP, ZWNJ, ZWJ, LRM, RLM
        | 0x202A..=0x202E     // Bidi embedding/override controls
        | 0x2060..=0x2064     // Word joiner & invisible math operators
        | 0x2066..=0x2069     // Bidi isolate controls
        | 0x20D0..=0x20FF     // Combining Diacritical Marks for Symbols
        | 0xFE00..=0xFE0F     // Variation Selectors
        | 0xFE20..=0xFE2F     // Combining Half Marks
        | 0xFEFF              // Zero Width No-Break Space / BOM
        | 0xE0001             // Language tag
        | 0xE0020..=0xE007F   // Tag characters
        | 0xE0100..=0xE01EF   // Variation Selectors Supplement
    )
}

/// Returns `true` for full-width CJK ideographs, kana, Hangul, CJK/full-width
/// punctuation, and enclosed/compatibility East Asian forms.
#[inline]
fn is_full_width_cjk(ch: char) -> bool {
    let cp = ch as u32;
    matches!(
        cp,
        0x1100..=0x115F       // Hangul Jamo initials
        | 0x2E80..=0x2EFF     // CJK Radicals Supplement
        | 0x2F00..=0x2FDF     // Kangxi Radicals
        | 0x3000..=0x303F     // CJK Symbols and Punctuation
        | 0x3040..=0x309F     // Hiragana
        | 0x30A0..=0x30FF     // Katakana
        | 0x3100..=0x312F     // Bopomofo
        | 0x3130..=0x318F     // Hangul Compatibility Jamo
        | 0x3190..=0x31FF     // Kanbun, Bopomofo Ext, CJK Strokes, Katakana Phonetic Ext
        | 0x3200..=0x32FF     // Enclosed CJK Letters and Months
        | 0x3300..=0x33FF     // CJK Compatibility
        | 0x3400..=0x4DBF     // CJK Unified Ideographs Extension A
        | 0x4E00..=0x9FFF     // CJK Unified Ideographs
        | 0xA960..=0xA97F     // Hangul Jamo Extended-A
        | 0xAC00..=0xD7A3     // Hangul Syllables
        | 0xF900..=0xFAFF     // CJK Compatibility Ideographs
        | 0xFE10..=0xFE19     // Vertical Forms
        | 0xFE30..=0xFE4F     // CJK Compatibility Forms
        | 0xFE50..=0xFE6B     // Small Form Variants
        | 0xFF01..=0xFF60     // Full-width ASCII variants & punctuation
        | 0xFFE0..=0xFFE6     // Full-width currency/symbols
        | 0x20000..=0x2FFFD   // CJK Extensions B-F (SIP)
        | 0x30000..=0x3FFFD   // CJK Extensions G-I (TIP)
    )
}

/// Returns `true` for half-width Katakana, half-width Hangul, and half-width forms.
#[inline]
fn is_half_width_cjk(ch: char) -> bool {
    let cp = ch as u32;
    matches!(cp, 0xFF61..=0xFF9F | 0xFFA0..=0xFFDC | 0xFFE8..=0xFFEE)
}

/// Returns `true` for common emoji and pictographic Unicode blocks.
#[inline]
fn is_emoji_or_pictograph(ch: char) -> bool {
    let cp = ch as u32;
    matches!(
        cp,
        0x231A..=0x231B
        | 0x23E9..=0x23F3
        | 0x23F8..=0x23FA
        | 0x2600..=0x26FF
        | 0x2700..=0x27BF
        | 0x2B50
        | 0x2B55
        | 0x1F000..=0x1FAFF
    )
}

/// Computes the uncached advance factor in em units for a single character and style.
fn compute_char_advance_em(ch: char, style: FontStyleKey) -> f32 {
    if is_zero_width_or_combining(ch) {
        return 0.0;
    }

    if style.monospace {
        if ch == '\t' {
            return MONOSPACE_TAB_EM;
        }
        if is_full_width_cjk(ch) || is_emoji_or_pictograph(ch) {
            return FULL_WIDTH_EM;
        }
        return MONOSPACE_ADVANCE_EM;
    }

    if ch.is_ascii() {
        let base = ASCII_ADVANCES_EM[ch as usize];
        return if style.bold {
            base * BOLD_PROPORTIONAL_MULT
        } else {
            base
        };
    }

    if is_full_width_cjk(ch) || is_emoji_or_pictograph(ch) {
        return FULL_WIDTH_EM;
    }
    if is_half_width_cjk(ch) {
        return HALF_WIDTH_EM;
    }

    let cp = ch as u32;
    let base = match cp {
        // Typographic & Unicode spaces
        0x00A0 | 0x2008 => 0.27, // NBSP, punctuation space
        0x2000 | 0x2002 => 0.50, // en quad, en space
        0x2001 | 0x2003 => 1.00, // em quad, em space
        0x2004 => 0.33,          // three-per-em space
        0x2005 => 0.25,          // four-per-em space
        0x2006 => 0.17,          // six-per-em space
        0x2007 => 0.54,          // figure space
        0x2009 | 0x202F => 0.20, // thin space, narrow NBSP
        0x200A => 0.10,          // hair space
        0x205F => 0.22,          // medium mathematical space

        // Common Latin typographic punctuation & dashes
        0x2018 | 0x2019 | 0x2032 => 0.22, // ‘ ’ ′
        0x201C | 0x201D | 0x2033 => 0.38, // “ ” ″
        0x2013 => 0.52,                   // – en dash
        0x2014 | 0x2015 => 0.90,          // — em dash / horizontal bar
        0x2026 => 0.86,                   // … ellipsis
        0x00B7 => 0.27,                   // · middle dot
        0x2022 => 0.36,                   // • bullet
        0x00AB | 0x00BB => 0.48,          // « »
        0x2039 | 0x203A => 0.30,          // ‹ ›
        0x00A9 | 0x00AE => 0.76,          // © ®
        0x2122 => 0.78,                   // ™
        0x00B0 => 0.38,                   // ° degree
        0x00A2..=0x00A5 => 0.54,          // ¢ £ ¤ ¥
        0x20AC => 0.54,                   // €
        0x00A7 | 0x00B6 => 0.52,          // § ¶

        // Latin-1 / Latin Extended common approximations
        0x00C6 | 0x0152 => 0.88,                  // Æ Œ
        0x00E6 | 0x0153 => 0.78,                  // æ œ
        0x00DF => 0.54,                           // ß
        0x00CC..=0x00CF => 0.33,                  // Ì Í Î Ï
        0x00EC..=0x00EF => 0.27,                  // ì í î ï
        0x00C0..=0x00D6 | 0x00D8..=0x00DE => 0.66, // Uppercase Latin-1
        0x00E0..=0x00F6 | 0x00F8..=0x00FF => 0.52, // Lowercase Latin-1

        // Greek letters
        0x0399 => 0.33,          // Ι
        0x039C => 0.86,          // Μ
        0x03A9 => 0.74,          // Ω
        0x0391..=0x03A8 => 0.68, // Uppercase Greek
        0x03B9 => 0.28,          // ι
        0x03BC => 0.56,          // μ
        0x03C9 => 0.68,          // ω
        0x03B1..=0x03C8 => 0.54, // Lowercase Greek

        // Math operators & arrows
        0x2211 | 0x220F => 0.82,                                     // ∑ ∏
        0x222B..=0x2230 => 0.54,                                     // ∫ ∬ ∭ ∮
        0x221E => 0.84,                                              // ∞
        0x2200 | 0x2203 | 0x2202 | 0x2207 => 0.68,                   // ∀ ∃ ∂ ∇
        0x00B1 | 0x00D7 | 0x00F7 | 0x2200..=0x22FF | 0x2190..=0x21FF => 0.58,

        // General Latin Extended / Cyrillic / fallback
        _ if ch.is_uppercase() => 0.66,
        _ => 0.56,
    };

    if style.bold {
        base * BOLD_PROPORTIONAL_MULT
    } else {
        base
    }
}

/// Returns the cached em-unit advance factor for `ch` and `style`.
#[inline]
fn char_advance_em_cached(ch: char, style: FontStyleKey) -> f32 {
    if ch.is_ascii() {
        return compute_char_advance_em(ch, style);
    }

    let key = CharCacheKey {
        ch,
        style_bucket: style.bucket(),
    };

    if let Ok(cache) = non_ascii_cache().read() {
        if let Some(&cached) = cache.get(&key) {
            return cached;
        }
    }

    let computed = compute_char_advance_em(ch, style);

    if let Ok(mut cache) = non_ascii_cache().write() {
        if cache.len() >= MAX_CACHE_ENTRIES {
            // Simple bounded reset when an unusually diverse document fills the cache.
            cache.clear();
        }
        cache.insert(key, computed);
    }

    computed
}

/// Common Latin kerning pair adjustments in em units (negative tightens spacing).
#[inline]
fn kerning_pair_em(prev: char, next: char) -> f32 {
    match (prev, next) {
        ('A', 'V') | ('V', 'A') | ('A', 'Y') | ('Y', 'A') => -0.08,
        ('L', 'T') | ('L', 'V') | ('L', 'Y') => -0.08,
        ('A', 'T') | ('T', 'A') | ('T', 'o') => -0.07,
        ('A', 'W') | ('W', 'A') | ('L', 'W') | ('P', 'A') => -0.06,
        ('T', 'a') | ('T', 'e') | ('T', 'y') => -0.06,
        ('Y', 'a') | ('Y', 'o') | ('V', 'a') | ('V', 'o') => -0.06,
        ('F', 'A') | ('T', 'r') | ('T', 'u') | ('W', 'o') | ('Y', 'e') | ('V', 'e') => -0.05,
        ('W', 'e') | ('W', 'a') => -0.04,
        _ => 0.0,
    }
}

/// Fast advance width in pixels for a single character (kerning-free, thread-safe cached).
///
/// Non-finite, zero, or negative `font_size_px` values safely return `0.0`.
pub fn measure_char_advance(ch: char, font_size_px: f32, style: FontStyleKey) -> f32 {
    let fs = sanitize_font_size(font_size_px);
    if fs == 0.0 {
        return 0.0;
    }
    char_advance_em_cached(ch, style) * fs
}

/// Fast advance width in pixels for a contiguous text run (includes Latin kerning pairs
/// like `AV`, `To`, `Wa` when `style.monospace` is `false`).
///
/// Combining marks and zero-width characters do not break kerning between their
/// surrounding base characters. Non-finite, zero, or negative `font_size_px` values
/// safely return `0.0`.
pub fn measure_text_advance(text: &str, font_size_px: f32, style: FontStyleKey) -> f32 {
    let fs = sanitize_font_size(font_size_px);
    if fs == 0.0 || text.is_empty() {
        return 0.0;
    }

    let kern_mult = if style.bold {
        BOLD_PROPORTIONAL_MULT
    } else {
        1.0
    };
    let mut total_em = 0.0f32;
    let mut prev_base: Option<char> = None;

    for ch in text.chars() {
        total_em += char_advance_em_cached(ch, style);
        if is_zero_width_or_combining(ch) {
            continue;
        }
        if !style.monospace {
            if let Some(prev) = prev_base {
                total_em += kerning_pair_em(prev, ch) * kern_mult;
            }
        }
        prev_base = Some(ch);
    }

    (total_em * fs).max(0.0)
}

/// Returns approximate baseline ascent fraction (`0.80`) and descent fraction (`0.20`).
///
/// Both values are unit-em fractions summing to `1.0`; multiply by a sanitized
/// `font_size_px` to obtain pixel ascent and descent.
pub fn vertical_metrics(font_size_px: f32) -> (f32, f32) {
    let _ = sanitize_font_size(font_size_px);
    (BASELINE_ASCENT_FRACTION, BASELINE_DESCENT_FRACTION)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::thread;

    const REGULAR: FontStyleKey = FontStyleKey {
        bold: false,
        italic: false,
        monospace: false,
    };
    const BOLD: FontStyleKey = FontStyleKey {
        bold: true,
        italic: false,
        monospace: false,
    };
    const ITALIC: FontStyleKey = FontStyleKey {
        bold: false,
        italic: true,
        monospace: false,
    };
    const MONO: FontStyleKey = FontStyleKey {
        bold: false,
        italic: false,
        monospace: true,
    };
    const MONO_BOLD: FontStyleKey = FontStyleKey {
        bold: true,
        italic: false,
        monospace: true,
    };

    fn assert_close(actual: f32, expected: f32, eps: f32, ctx: &str) {
        assert!(
            (actual - expected).abs() <= eps,
            "{ctx}: expected {expected}, got {actual} (diff {})",
            (actual - expected).abs()
        );
    }

    #[test]
    fn narrow_vs_wide_latin() {
        let fs = 20.0;
        let narrow = ['i', 'l', 'j', 't', 'f', 'r', 'I', '.', ',', ':', ';', '!', '|', '\''];
        let wide = ['m', 'w', 'M', 'W', 'G', 'Q', 'O', '@', '%', '#'];
        for n in narrow {
            let nw = measure_char_advance(n, fs, REGULAR);
            for w in wide {
                let ww = measure_char_advance(w, fs, REGULAR);
                assert!(
                    nw < ww,
                    "expected narrow '{n}' ({nw}) < wide '{w}' ({ww})"
                );
            }
        }
        assert!(measure_char_advance('i', fs, REGULAR) < measure_char_advance('a', fs, REGULAR));
        assert!(measure_char_advance('a', fs, REGULAR) < measure_char_advance('m', fs, REGULAR));
    }

    #[test]
    fn tabular_digits_uniform() {
        let fs = 16.0;
        let expected = fs * 0.54;
        for d in '0'..='9' {
            assert_close(
                measure_char_advance(d, fs, REGULAR),
                expected,
                1e-4,
                "tabular digit",
            );
        }
    }

    #[test]
    fn monospace_uniform_and_full_width_cjk() {
        let fs = 18.0;
        let expected_narrow = fs * 0.60;
        for ch in ['i', 'l', 'm', 'W', '0', '9', '.', '@', 'é', 'ｱ'] {
            assert_close(
                measure_char_advance(ch, fs, MONO),
                expected_narrow,
                1e-4,
                "mono narrow char",
            );
            assert_close(
                measure_char_advance(ch, fs, MONO_BOLD),
                expected_narrow,
                1e-4,
                "mono bold same width",
            );
        }
        for ch in ['中', 'あ', 'ア', '한', '，', '。'] {
            assert_close(
                measure_char_advance(ch, fs, MONO),
                fs * 1.00,
                1e-4,
                "mono full-width CJK",
            );
        }
        assert_close(measure_char_advance('\t', fs, MONO), fs * 2.40, 1e-4, "mono tab");
    }

    #[test]
    fn cjk_half_width_zero_width_and_emoji() {
        let fs = 24.0;
        for ch in ['漢', '字', 'ひ', 'カ', '한', '글', '。', '，', '「', '」', 'Ａ', '！', '　'] {
            assert_close(
                measure_char_advance(ch, fs, REGULAR),
                fs,
                1e-4,
                "full-width CJK",
            );
            assert_close(
                measure_char_advance(ch, fs, BOLD),
                fs,
                1e-4,
                "bold CJK stays 1.0em",
            );
        }
        for ch in ['ｱ', 'ｲ', 'ｳ', 'ｶ', 'ﾟ'] {
            assert_close(
                measure_char_advance(ch, fs, REGULAR),
                fs * 0.50,
                1e-4,
                "half-width Katakana",
            );
        }
        for ch in ['\u{0301}', '\u{0308}', '\u{200B}', '\u{200C}', '\u{200D}', '\u{FEFF}', '\n', '\r'] {
            assert_close(
                measure_char_advance(ch, fs, REGULAR),
                0.0,
                1e-6,
                "zero-width or combining",
            );
            assert_close(
                measure_char_advance(ch, fs, MONO),
                0.0,
                1e-6,
                "mono zero-width or combining",
            );
        }
        for ch in ['😀', '🚀', '❤'] {
            assert_close(
                measure_char_advance(ch, fs, REGULAR),
                fs,
                1e-4,
                "emoji advance",
            );
        }
    }

    #[test]
    fn bold_widens_proportional_latin_only() {
        let fs = 20.0;
        let reg_a = measure_char_advance('a', fs, REGULAR);
        let bold_a = measure_char_advance('a', fs, BOLD);
        assert_close(bold_a, reg_a * 1.05, 1e-4, "bold Latin ~1.05x");

        let reg_e_acute = measure_char_advance('é', fs, REGULAR);
        let bold_e_acute = measure_char_advance('é', fs, BOLD);
        assert_close(bold_e_acute, reg_e_acute * 1.05, 1e-4, "bold accented Latin ~1.05x");

        let reg_it = measure_char_advance('a', fs, ITALIC);
        assert_close(reg_it, reg_a, 1e-4, "italic matches regular advance");
    }

    #[test]
    fn kerning_pairs_tighten_proportional_not_mono() {
        let fs = 32.0;
        let pairs = [
            "AV", "AW", "AY", "AT", "VA", "WA", "YA", "Ta", "Te", "To", "Tr", "Tu", "Ty", "We",
            "Wo", "Ya", "Yo", "LT", "LV", "LW", "LY", "PA", "FA",
        ];
        for pair in pairs {
            let mut chars = pair.chars();
            let c1 = chars.next().unwrap();
            let c2 = chars.next().unwrap();

            let unkerned = measure_char_advance(c1, fs, REGULAR)
                + measure_char_advance(c2, fs, REGULAR);
            let kerned = measure_text_advance(pair, fs, REGULAR);
            assert!(
                kerned < unkerned,
                "expected kerning pair '{pair}' to tighten: kerned={kerned} unkerned={unkerned}"
            );

            let mono_sum =
                measure_char_advance(c1, fs, MONO) + measure_char_advance(c2, fs, MONO);
            let mono_run = measure_text_advance(pair, fs, MONO);
            assert_close(mono_run, mono_sum, 1e-4, "monospace disables kerning");
        }

        // Combining mark should not suppress kerning between base glyphs.
        let accented_to = measure_text_advance("T\u{0301}o", fs, REGULAR);
        let plain_to = measure_text_advance("To", fs, REGULAR);
        assert_close(accented_to, plain_to, 1e-4, "combining mark preserves kerning");

        // Non-kerning pair equals sum of individual advances.
        let plain = measure_text_advance("ab", fs, REGULAR);
        let sum = measure_char_advance('a', fs, REGULAR) + measure_char_advance('b', fs, REGULAR);
        assert_close(plain, sum, 1e-4, "non-kerned pair matches sum");
    }

    #[test]
    fn sanitizes_invalid_font_sizes() {
        for bad in [0.0, -1.0, -100.0, f32::NAN, f32::INFINITY, f32::NEG_INFINITY] {
            assert_eq!(measure_char_advance('A', bad, REGULAR), 0.0);
            assert_eq!(measure_text_advance("Hello World", bad, REGULAR), 0.0);
            let (asc, desc) = vertical_metrics(bad);
            assert_close(asc + desc, 1.0, 1e-5, "vertical metrics remain normalized");
        }
        assert_eq!(measure_text_advance("", 16.0, REGULAR), 0.0);
    }

    #[test]
    fn vertical_metrics_fractions() {
        let (asc, desc) = vertical_metrics(16.0);
        assert_close(asc, 0.80, 1e-5, "ascent fraction");
        assert_close(desc, 0.20, 1e-5, "descent fraction");
        assert_close(asc + desc, 1.00, 1e-5, "sum to 1.0");
    }

    #[test]
    fn thread_safe_cached_non_ascii_reads() {
        let handles: Vec<_> = (0..4)
            .map(|_| {
                thread::spawn(|| {
                    for _ in 0..50 {
                        let w = measure_text_advance("你好世界αβγ😀", 16.0, REGULAR);
                        assert!(w > 0.0 && w.is_finite());
                    }
                })
            })
            .collect();
        for h in handles {
            h.join().unwrap();
        }
    }
}
