//! Folder names on the wire: IMAP writes them in modified UTF-7 (RFC 3501, 5.1.3), e.g.
//! `Entw&APw-rfe`. Everywhere else in Maillet they are plain text.

use base64::alphabet;
use base64::engine::{general_purpose::NO_PAD, GeneralPurpose};
use base64::Engine;

/// Base64 with `,` instead of `/`, without padding.
const B64: GeneralPurpose = GeneralPurpose::new(&alphabet::IMAP_MUTF7, NO_PAD);

/// The name as sent to the server.
pub fn encode(name: &str) -> String {
    fn flush(run: &mut Vec<u8>, out: &mut String) {
        if !run.is_empty() {
            out.push('&');
            out.push_str(&B64.encode(&run));
            out.push('-');
            run.clear();
        }
    }
    let (mut out, mut run) = (String::with_capacity(name.len()), Vec::new());
    for c in name.chars() {
        if matches!(c, ' '..='~') {
            flush(&mut run, &mut out);
            out.push(c);
            if c == '&' {
                out.push('-');
            }
        } else {
            run.extend(c.encode_utf16(&mut [0; 2]).iter().flat_map(|u| u.to_be_bytes()));
        }
    }
    flush(&mut run, &mut out);
    out
}

/// The readable name; a name that is not valid modified UTF-7 stays as it is (some servers send
/// plain UTF-8).
pub fn decode(raw: &str) -> String {
    try_decode(raw).unwrap_or_else(|| raw.to_string())
}

fn try_decode(raw: &str) -> Option<String> {
    let (mut out, mut rest) = (String::with_capacity(raw.len()), raw);
    while let Some(start) = rest.find('&') {
        out.push_str(&rest[..start]);
        let (code, after) = rest[start + 1..].split_once('-')?;
        if code.is_empty() {
            out.push('&');
        } else {
            let bytes = B64.decode(code).ok().filter(|b| b.len() % 2 == 0)?;
            let units: Vec<u16> = bytes.chunks(2).map(|p| u16::from_be_bytes([p[0], p[1]])).collect();
            out.push_str(&String::from_utf16(&units).ok()?);
        }
        rest = after;
    }
    out.push_str(rest);
    Some(out)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_names_survive_both_ways() {
        for (plain, wire) in [("INBOX", "INBOX"), ("Entwürfe", "Entw&APw-rfe"), ("R&D", "R&-D"), ("Büro/Köln 😀", "B&APw-ro/K&APY-ln &2D3eAA-"), ("台北", "&U,BTFw-")] {
            assert_eq!(encode(plain), wire);
            assert_eq!(decode(wire), plain);
        }
    }

    #[test]
    fn test_invalid_names_stay() {
        for raw in ["Entwürfe", "R&D", "A&B-C", "Q & A - x"] {
            assert_eq!(decode(raw), raw);
        }
    }
}
