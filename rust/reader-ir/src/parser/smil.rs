use quick_xml::events::Event;
use quick_xml::Reader as XmlReader;

pub use crate::SmilSyncPoint;

use super::html::resolve_safe_archive_path;

/// Maximum number of `.smil` overlay documents read from a single EPUB.
pub const MAX_SMIL_FILES_PER_BOOK: usize = 512;
/// Maximum byte size read from a single `.smil` overlay document.
pub const MAX_SMIL_FILE_BYTES: usize = 4 * 1024 * 1024;
/// Maximum number of sync points retained across a single EPUB.
pub const MAX_SMIL_SYNC_POINTS: usize = 50_000;
/// Maximum `<seq>` nesting depth tracked for inherited `epub:textref`.
const MAX_SEQ_DEPTH: usize = 64;

#[derive(Debug, Default)]
struct ParState {
    text_src: Option<String>,
    audio_src: Option<String>,
    clip_begin_ms: Option<u64>,
    clip_end_ms: Option<u64>,
}

/// Parses an EPUB 3 Media Overlay `.smil` XML document into bounded [`SmilSyncPoint`] entries.
///
/// Relative `text` and `audio` references are resolved against `smil_path`.
/// Malformed XML stops parsing cleanly and returns all valid points parsed so far.
pub fn parse_smil(xml: &str, smil_path: &str, max_points: usize) -> Vec<SmilSyncPoint> {
    if max_points == 0 {
        return Vec::new();
    }
    let mut reader = XmlReader::from_str(xml);
    let mut buf = Vec::new();
    let mut out = Vec::new();
    let mut seq_textref_stack: Vec<Option<String>> = Vec::new();
    let mut current_par: Option<ParState> = None;

    loop {
        match reader.read_event_into(&mut buf) {
            Ok(Event::Start(ref e)) => {
                let tag = local_name(e.name().as_ref()).to_ascii_lowercase();
                match tag.as_str() {
                    "seq" => {
                        if seq_textref_stack.len() < MAX_SEQ_DEPTH {
                            let textref = find_attr_ci(e, "textref").filter(|s| !s.trim().is_empty());
                            seq_textref_stack.push(textref);
                        }
                    }
                    "par" => {
                        current_par = Some(ParState::default());
                    }
                    "text" => {
                        if let Some(par) = current_par.as_mut() {
                            if let Some(src) = find_attr_ci(e, "src") {
                                par.text_src = Some(src);
                            }
                        }
                    }
                    "audio" => {
                        if let Some(par) = current_par.as_mut() {
                            apply_audio_attrs(par, e);
                        }
                    }
                    _ => {}
                }
            }
            Ok(Event::Empty(ref e)) => {
                let tag = local_name(e.name().as_ref()).to_ascii_lowercase();
                match tag.as_str() {
                    "text" => {
                        if let Some(par) = current_par.as_mut() {
                            if let Some(src) = find_attr_ci(e, "src") {
                                par.text_src = Some(src);
                            }
                        }
                    }
                    "audio" => {
                        if let Some(par) = current_par.as_mut() {
                            apply_audio_attrs(par, e);
                        }
                    }
                    _ => {}
                }
            }
            Ok(Event::End(ref e)) => {
                let tag = local_name(e.name().as_ref()).to_ascii_lowercase();
                match tag.as_str() {
                    "par" => {
                        if let Some(par) = current_par.take() {
                            let inherited_textref = seq_textref_stack
                                .iter()
                                .rev()
                                .find_map(|opt| opt.as_deref());
                            if let Some(point) = finalize_par(par, smil_path, inherited_textref) {
                                out.push(point);
                                if out.len() >= max_points {
                                    break;
                                }
                            }
                        }
                    }
                    "seq" => {
                        seq_textref_stack.pop();
                    }
                    _ => {}
                }
            }
            Ok(Event::Eof) | Err(_) => break,
            _ => {}
        }
        buf.clear();
    }

    out
}

fn apply_audio_attrs(par: &mut ParState, e: &quick_xml::events::BytesStart<'_>) {
    for attr in e.attributes().flatten() {
        let key = local_name(attr.key.as_ref()).to_ascii_lowercase();
        let Ok(val) = attr.unescape_value() else {
            continue;
        };
        match key.as_str() {
            "src" => par.audio_src = Some(val.into_owned()),
            "clipbegin" | "clip-begin" => par.clip_begin_ms = parse_smil_clock_ms(&val),
            "clipend" | "clip-end" => par.clip_end_ms = parse_smil_clock_ms(&val),
            _ => {}
        }
    }
}

fn finalize_par(
    par: ParState,
    smil_path: &str,
    inherited_textref: Option<&str>,
) -> Option<SmilSyncPoint> {
    let raw_audio = par.audio_src?.trim().to_string();
    if raw_audio.is_empty() {
        return None;
    }
    let audio_href = resolve_safe_archive_path(smil_path, &raw_audio)?;
    if audio_href.is_empty() {
        return None;
    }

    let raw_text = par
        .text_src
        .as_deref()
        .or(inherited_textref)?
        .trim();
    if raw_text.is_empty() {
        return None;
    }

    let (file_part, anchor_id) = match raw_text.split_once('#') {
        Some((f, a)) => (f.trim(), a.trim().to_string()),
        None => (raw_text, String::new()),
    };

    let text_href = if !file_part.is_empty() {
        resolve_safe_archive_path(smil_path, file_part)?
    } else if let Some(seq_ref) = inherited_textref {
        let (seq_file, _) = seq_ref.trim().split_once('#').unwrap_or((seq_ref.trim(), ""));
        resolve_safe_archive_path(smil_path, seq_file)?
    } else {
        String::new()
    };

    if text_href.is_empty() && anchor_id.is_empty() {
        return None;
    }

    let clip_begin_ms = par.clip_begin_ms.unwrap_or(0);
    let clip_end_ms = match par.clip_end_ms {
        Some(end) if end < clip_begin_ms => clip_begin_ms,
        Some(end) => end,
        None => 0,
    };

    Some(SmilSyncPoint {
        text_href,
        anchor_id,
        audio_href,
        clip_begin_ms,
        clip_end_ms,
    })
}

/// Parses a SMIL 3.0 clock value into milliseconds using checked/saturating integer math.
///
/// Supported forms:
/// - Optional `npt=` prefix (case-insensitive)
/// - Full clock: `hh:mm:ss` / `hh:mm:ss.fff`
/// - Partial clock: `mm:ss` / `mm:ss.ff`
/// - Timecount: `ms`, `s`, `min`, `h`, or bare numeric seconds (e.g. `12.5`)
pub fn parse_smil_clock_ms(raw: &str) -> Option<u64> {
    let mut s = raw.trim();
    if s.is_empty() {
        return None;
    }
    if s.len() >= 4 && s[..4].eq_ignore_ascii_case("npt=") {
        s = s[4..].trim();
        if s.is_empty() {
            return None;
        }
    }

    let lower = s.to_ascii_lowercase();
    if let Some(num) = lower.strip_suffix("ms") {
        return parse_scaled_decimal(num.trim(), 1);
    }
    if let Some(num) = lower.strip_suffix("min") {
        return parse_scaled_decimal(num.trim(), 60_000);
    }
    if let Some(num) = lower.strip_suffix('h') {
        return parse_scaled_decimal(num.trim(), 3_600_000);
    }
    if let Some(num) = lower.strip_suffix('s') {
        return parse_scaled_decimal(num.trim(), 1_000);
    }

    if s.contains(':') {
        let parts: Vec<&str> = s.split(':').collect();
        return match parts.as_slice() {
            [mm, ss] => {
                let minutes = parse_u64_digits(mm)?;
                let sec_ms = parse_clock_seconds_ms(ss)?;
                Some(minutes.saturating_mul(60_000).saturating_add(sec_ms))
            }
            [hh, mm, ss] => {
                let hours = parse_u64_digits(hh)?;
                let minutes = parse_u64_digits(mm)?;
                if minutes >= 60 {
                    return None;
                }
                let sec_ms = parse_clock_seconds_ms(ss)?;
                Some(
                    hours
                        .saturating_mul(3_600_000)
                        .saturating_add(minutes.saturating_mul(60_000))
                        .saturating_add(sec_ms),
                )
            }
            _ => None,
        };
    }

    // Bare timecount defaults to seconds per SMIL 3.0.
    parse_scaled_decimal(s, 1_000)
}

fn parse_clock_seconds_ms(raw: &str) -> Option<u64> {
    let int_part = raw.split('.').next().unwrap_or("");
    let whole_secs = parse_u64_digits(int_part)?;
    if whole_secs >= 60 {
        return None;
    }
    parse_scaled_decimal(raw, 1_000)
}

fn parse_u64_digits(raw: &str) -> Option<u64> {
    if raw.is_empty() || !raw.bytes().all(|b| b.is_ascii_digit()) {
        return None;
    }
    let mut acc: u64 = 0;
    for b in raw.bytes() {
        acc = acc.saturating_mul(10).saturating_add((b - b'0') as u64);
    }
    Some(acc)
}

/// Parses a non-negative decimal string multiplied by `scale` (integer math, half-up rounding).
fn parse_scaled_decimal(raw: &str, scale: u64) -> Option<u64> {
    if raw.is_empty() {
        return None;
    }
    let (int_str, frac_str) = match raw.split_once('.') {
        Some((i, f)) => {
            if f.is_empty() || f.contains('.') {
                return None;
            }
            (i, Some(f))
        }
        None => (raw, None),
    };
    if int_str.is_empty() || !int_str.bytes().all(|b| b.is_ascii_digit()) {
        return None;
    }
    let int_val = parse_u64_digits(int_str)?;
    let mut total = int_val.saturating_mul(scale);

    if let Some(frac) = frac_str {
        if !frac.bytes().all(|b| b.is_ascii_digit()) {
            return None;
        }
        let mut numer: u128 = 0;
        let mut denom: u128 = 1;
        for b in frac.bytes().take(9) {
            numer = numer * 10 + (b - b'0') as u128;
            denom *= 10;
        }
        let scaled = numer.saturating_mul(scale as u128);
        // Half-up rounding for fractional remainder.
        let frac_val = ((scaled + denom / 2) / denom) as u64;
        total = total.saturating_add(frac_val);
    }

    Some(total)
}

fn find_attr_ci(e: &quick_xml::events::BytesStart<'_>, target: &str) -> Option<String> {
    for attr in e.attributes().flatten() {
        if local_name(attr.key.as_ref()).eq_ignore_ascii_case(target) {
            if let Ok(v) = attr.unescape_value() {
                return Some(v.into_owned());
            }
        }
    }
    None
}

fn local_name(raw: &[u8]) -> &str {
    let s = std::str::from_utf8(raw).unwrap_or("");
    match s.rfind(':') {
        Some(idx) => &s[idx + 1..],
        None => s,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn clock_parser_handles_all_supported_formats() {
        assert_eq!(parse_smil_clock_ms("01:02:03.456"), Some(3_723_456));
        assert_eq!(parse_smil_clock_ms("0:00:05.250"), Some(5_250));
        assert_eq!(parse_smil_clock_ms("02:30.45"), Some(150_450));
        assert_eq!(parse_smil_clock_ms("02:30"), Some(150_000));
        assert_eq!(parse_smil_clock_ms("12.345s"), Some(12_345));
        assert_eq!(parse_smil_clock_ms("12s"), Some(12_000));
        assert_eq!(parse_smil_clock_ms("450ms"), Some(450));
        assert_eq!(parse_smil_clock_ms("12.5ms"), Some(13));
        assert_eq!(parse_smil_clock_ms("1.5min"), Some(90_000));
        assert_eq!(parse_smil_clock_ms("0.5h"), Some(1_800_000));
        assert_eq!(parse_smil_clock_ms("12.5"), Some(12_500));
        assert_eq!(parse_smil_clock_ms("npt=0:01:02.300"), Some(62_300));
        assert_eq!(parse_smil_clock_ms("NPT= 12.5s "), Some(12_500));
        assert_eq!(parse_smil_clock_ms("npt=250ms"), Some(250));
        assert_eq!(parse_smil_clock_ms("0:00:00.000"), Some(0));
    }

    #[test]
    fn clock_parser_rejects_invalid_and_saturates_overflow() {
        assert_eq!(parse_smil_clock_ms(""), None);
        assert_eq!(parse_smil_clock_ms("npt="), None);
        assert_eq!(parse_smil_clock_ms("abc"), None);
        assert_eq!(parse_smil_clock_ms("-5s"), None);
        assert_eq!(parse_smil_clock_ms("1:2:3:4"), None);
        assert_eq!(parse_smil_clock_ms("01:65:00"), None);
        assert_eq!(parse_smil_clock_ms("01:00:75.0"), None);
        assert_eq!(parse_smil_clock_ms("12..3s"), None);
        assert_eq!(parse_smil_clock_ms("12.s"), None);
        assert_eq!(
            parse_smil_clock_ms("99999999999999999999999999s"),
            Some(u64::MAX)
        );
    }

    #[test]
    fn parses_seq_par_and_resolves_relative_paths() {
        let xml = r##"<?xml version="1.0" encoding="UTF-8"?>
<smil xmlns="http://www.w3.org/ns/SMIL" xmlns:epub="http://www.idpf.org/2007/ops" version="3.0">
  <body>
    <seq id="s1" epub:textref="../text/ch1.xhtml">
      <par id="p1">
        <text src="../text/ch1.xhtml#s01"/>
        <audio src="../audio/ch1.mp3" clipBegin="00:00:01.250" clipEnd="00:00:04.500"/>
      </par>
      <seq id="s2">
        <par id="p2">
          <text src="#s02"/>
          <audio src="../audio/ch1.mp3" clipBegin="01:02.34" clipEnd="npt=65.5s"/>
        </par>
        <par id="p3">
          <text src="../text/ch1.xhtml#s03"/>
          <audio src="../audio/ch1.mp3" clipBegin="65500ms" clipEnd="70s"/>
        </par>
      </seq>
      <par id="p4">
        <text src="../text/ch1.xhtml#s04"/>
        <audio src="../audio/ch1.mp3" clipBegin="10s" clipEnd="5s"/>
      </par>
      <par id="p5">
        <text src="../text/ch1.xhtml#s05"/>
        <audio src="../audio/ch1.mp3"/>
      </par>
    </seq>
  </body>
</smil>"##;

        let pts = parse_smil(xml, "OEBPS/smil/ch1.smil", 100);
        assert_eq!(pts.len(), 5);
        assert_eq!(
            pts[0],
            SmilSyncPoint {
                text_href: "OEBPS/text/ch1.xhtml".to_string(),
                anchor_id: "s01".to_string(),
                audio_href: "OEBPS/audio/ch1.mp3".to_string(),
                clip_begin_ms: 1_250,
                clip_end_ms: 4_500,
            }
        );
        assert_eq!(
            pts[1],
            SmilSyncPoint {
                text_href: "OEBPS/text/ch1.xhtml".to_string(),
                anchor_id: "s02".to_string(),
                audio_href: "OEBPS/audio/ch1.mp3".to_string(),
                clip_begin_ms: 62_340,
                clip_end_ms: 65_500,
            }
        );
        assert_eq!(pts[2].clip_begin_ms, 65_500);
        assert_eq!(pts[2].clip_end_ms, 70_000);
        // Out-of-order clipEnd clamps to clipBegin.
        assert_eq!(pts[3].clip_begin_ms, 10_000);
        assert_eq!(pts[3].clip_end_ms, 10_000);
        // Missing clipBegin/clipEnd default to 0.
        assert_eq!(pts[4].clip_begin_ms, 0);
        assert_eq!(pts[4].clip_end_ms, 0);

        // Respects max_points bound.
        assert_eq!(parse_smil(xml, "OEBPS/smil/ch1.smil", 2).len(), 2);
    }

    #[test]
    fn handles_malformed_xml_safely() {
        let truncated = r#"<smil><body><seq>
            <par><text src="ch1.xhtml#ok"/><audio src="a.mp3" clipBegin="1s" clipEnd="2s"/></par>
            <par><text src="ch1.xhtml#broken"/><audio src="a.mp3" clipBegin="3s""#;
        let pts = parse_smil(truncated, "OEBPS/ch1.smil", 10);
        assert_eq!(pts.len(), 1);
        assert_eq!(pts[0].anchor_id, "ok");

        assert!(parse_smil("", "OEBPS/empty.smil", 10).is_empty());
        assert!(parse_smil("<<<not xml>>>", "OEBPS/bad.smil", 10).is_empty());
    }
}
