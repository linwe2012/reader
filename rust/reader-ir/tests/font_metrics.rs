#![cfg(feature = "render")]

// Integration tests for `reader_ir::render::font_metrics`.
// Requires `pub mod font_metrics;` to be exposed in `src/render/mod.rs` during Phase 3 integration.

use reader_ir::render::font_metrics::{
    measure_char_advance, measure_text_advance, vertical_metrics, FontStyleKey,
};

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
const MONO: FontStyleKey = FontStyleKey {
    bold: false,
    italic: false,
    monospace: true,
};

#[test]
fn proportional_and_monospace_metrics() {
    let fs = 20.0;
    assert!(measure_char_advance('i', fs, REGULAR) < measure_char_advance('m', fs, REGULAR));
    assert!(measure_char_advance('I', fs, REGULAR) < measure_char_advance('W', fs, REGULAR));
    assert!(measure_char_advance('a', fs, BOLD) > measure_char_advance('a', fs, REGULAR));
    assert_eq!(
        measure_char_advance('i', fs, MONO),
        measure_char_advance('W', fs, MONO)
    );
    assert!((measure_char_advance('中', fs, REGULAR) - fs).abs() < 1e-4);
    assert!((measure_char_advance('ｱ', fs, REGULAR) - fs * 0.50).abs() < 1e-4);
    assert_eq!(measure_char_advance('\u{200B}', fs, REGULAR), 0.0);
    assert_eq!(measure_char_advance('\u{0301}', fs, REGULAR), 0.0);
}

#[test]
fn kerning_and_vertical_metrics() {
    let fs = 24.0;
    let unkerned =
        measure_char_advance('A', fs, REGULAR) + measure_char_advance('V', fs, REGULAR);
    assert!(measure_text_advance("AV", fs, REGULAR) < unkerned);

    let mono_sum = measure_char_advance('A', fs, MONO) + measure_char_advance('V', fs, MONO);
    assert!((measure_text_advance("AV", fs, MONO) - mono_sum).abs() < 1e-4);

    let (asc, desc) = vertical_metrics(fs);
    assert!((asc - 0.80).abs() < 1e-5);
    assert!((desc - 0.20).abs() < 1e-5);
}

#[test]
fn invalid_sizes_are_clamped_safely() {
    for bad in [f32::NAN, f32::INFINITY, -12.0, 0.0] {
        assert_eq!(measure_char_advance('M', bad, REGULAR), 0.0);
        assert_eq!(measure_text_advance("To AV", bad, REGULAR), 0.0);
    }
}
