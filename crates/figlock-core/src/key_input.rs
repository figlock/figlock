//! Live formatting of a Secret Key (`FL1-...`) or Recovery Key (`FLR1-...`) while it is typed or pasted.
//!
//! One implementation for every app (CLI, desktop, iPhone and iPad): the dash goes in after every four
//! characters, typed dashes and whitespace are ignored, case is folded, and the caret stays next to the
//! character it was next to. Characters that cannot be in a key are not registered at all (FIG-340); whether
//! what is left is a real key is still for `SecretKey::parse` and `RecoveryKey::parse` to decide.

use crate::secret_key::{b32_value, confusables};

const PREFIXES: [(&str, usize); 2] = [("FLR1", 56), ("FL1", 32)];

/// A body character as it is kept: upper case, `I` and `L` read as `1`, `O` as `0` (the same reading the key
/// parsers apply), and `None` for anything that cannot be in a key, so it is never registered.
fn body_char(c: char) -> Option<char> {
    let c = confusables(&c.to_ascii_uppercase().to_string())
        .chars()
        .next()?;
    b32_value(c).map(|_| c)
}

/// The formatted text and where the caret goes in it. `caret` is a count of `char`s into `text` and is
/// clamped to its length; the returned caret is a count of `char`s into the returned text.
///
/// Only characters that can be part of the key are kept: the `FL1` or `FLR1` prefix first (anything before it
/// is dropped), then the key alphabet. Typed dashes, whitespace and every other character are not registered.
/// A dash is added only once a character follows it, and a typed trailing dash is kept only at a group
/// boundary (then the caret goes to the end), so Backspace over the end of the text always shortens it.
pub fn format_key_input(text: &str, caret: usize) -> (String, usize) {
    let mut chars: Vec<char> = Vec::new();
    let mut kept_before_caret = 0usize;
    let mut found: Option<(&str, usize)> = None;
    for (i, c) in text.chars().enumerate() {
        let kept = if found.is_some() {
            body_char(c)
        } else {
            // Still inside the prefix: only a letter that continues `FL1` or `FLR1` counts.
            let c = c.to_ascii_uppercase();
            let mut next: String = chars.iter().collect();
            next.push(c);
            PREFIXES
                .iter()
                .any(|(p, _)| p.starts_with(&next))
                .then_some(c)
        };
        let Some(c) = kept else { continue };
        chars.push(c);
        if i < caret {
            kept_before_caret += 1;
        }
        if found.is_none() {
            let so_far: String = chars.iter().collect();
            found = PREFIXES.iter().find(|(p, _)| *p == so_far).copied();
        }
    }

    // "F" and "FL" could still become either prefix.
    let Some((prefix, body_len)) = found else {
        return (chars.iter().collect(), kept_before_caret);
    };

    let keep = (prefix.len() + body_len).min(chars.len());
    let mut out = String::new();
    let mut out_caret = 0usize;
    let mut placed = 0usize;
    for (n, c) in chars.iter().take(keep).enumerate() {
        // A dash before the first body character and before each later group of four.
        if n >= prefix.len() && (n - prefix.len()).is_multiple_of(4) {
            out.push('-');
        }
        out.push(*c);
        placed += 1;
        if placed <= kept_before_caret {
            out_caret = out.chars().count();
        }
    }
    // A dash the user typed right at a group boundary is kept, so a correctly dashed key typed one
    // character at a time is never rewritten under the keyboard. Anything else typed is dropped.
    let at_boundary = keep >= prefix.len() && (keep - prefix.len()).is_multiple_of(4);
    if text.ends_with('-') && at_boundary && keep < prefix.len() + body_len {
        out.push('-');
        out_caret = out.chars().count();
    }
    (out, out_caret)
}

const INVITE_LENGTH: usize = 20;

/// Live formatting of a pairing code (`XXXX-XXXX-XXXX-XXXX-XXXX`) while it is typed, pasted or scanned: the same
/// rules as [`format_key_input`] without a prefix. Only characters of the code alphabet are kept (`I` and `L`
/// read as `1`, `O` as `0`), upper case, at most 20, with a dash between groups of four once a character follows
/// it. Whether the result is a real code is for `invite_code_parse` to decide.
pub fn format_invite_input(text: &str, caret: usize) -> (String, usize) {
    let mut out = String::new();
    let mut out_caret = 0usize;
    let mut kept = 0usize;
    let mut kept_before_caret = 0usize;
    for (i, c) in text.chars().enumerate() {
        if kept == INVITE_LENGTH {
            break;
        }
        let Some(c) = body_char(c) else { continue };
        if kept > 0 && kept.is_multiple_of(4) {
            out.push('-');
        }
        out.push(c);
        kept += 1;
        if i < caret {
            kept_before_caret += 1;
        }
        if kept <= kept_before_caret {
            out_caret = out.chars().count();
        }
    }
    // A dash typed right at a group boundary is kept, so a code typed with its dashes is not rewritten.
    if text.ends_with('-') && kept > 0 && kept.is_multiple_of(4) && kept < INVITE_LENGTH {
        out.push('-');
        out_caret = out.chars().count();
    }
    (out, out_caret)
}

#[cfg(test)]
mod tests {
    use super::*;

    const KEY: &str = "FL1-ABCD-EFGH-JKMN-PQRS-TVWX-YZ01-2345-6789";
    const RECOVERY: &str =
        "FLR1-ABCD-EFGH-JKMN-PQRS-TVWX-YZ01-2345-6789-ABCD-EFGH-JKMN-PQRS-TVWX-YZ01";

    fn typed(full: &str) -> String {
        // Type one character at a time, the way a keyboard does, with the caret at the end.
        let mut s = String::new();
        for c in full.chars().filter(|c| *c != '-') {
            s.push(c);
            let (f, _) = format_key_input(&s, s.chars().count());
            s = f;
        }
        s
    }

    #[test]
    fn a_correctly_dashed_key_typed_with_its_dashes_is_never_rewritten() {
        for full in [KEY, RECOVERY] {
            let mut s = String::new();
            for c in full.chars() {
                s.push(c);
                let (f, caret) = format_key_input(&s, s.chars().count());
                // Only the dash that follows a full group may be added, never changed.
                if f != s {
                    assert_eq!(f, format!("{}-{}", &s[..s.len() - 1], c), "at {s}");
                    s = f;
                }
                assert_eq!(caret, s.chars().count());
            }
            assert_eq!(s, full);
        }
    }

    #[test]
    fn typing_one_character_at_a_time_inserts_the_dashes() {
        assert_eq!(typed(KEY), KEY);
        assert_eq!(typed(RECOVERY), RECOVERY);
    }

    #[test]
    fn a_dash_appears_only_with_the_character_after_it() {
        assert_eq!(format_key_input("FL1", 3).0, "FL1");
        assert_eq!(format_key_input("FL1-ABCD", 8).0, "FL1-ABCD");
        assert_eq!(format_key_input("FL1-ABCDE", 9).0, "FL1-ABCD-E");
        // Backspacing the dash itself leaves no stray dash.
        assert_eq!(format_key_input("FL1-ABCD", 8).0, "FL1-ABCD");
        // A typed dash is kept at a group boundary, not elsewhere or at the full length.
        assert_eq!(format_key_input("FL1-", 4).0, "FL1-");
        assert_eq!(format_key_input("FL1-ABCD-", 9).0, "FL1-ABCD-");
        assert_eq!(format_key_input("FL1-AB-", 7).0, "FL1-AB");
        assert_eq!(format_key_input(&format!("{KEY}-"), 45).0, KEY);
    }

    #[test]
    fn a_paste_with_or_without_dashes_gives_the_same_text() {
        let flat = KEY.replace('-', "");
        assert_eq!(format_key_input(&flat, flat.len()).0, KEY);
        assert_eq!(format_key_input(KEY, KEY.len()).0, KEY);
        assert_eq!(format_key_input(&KEY.to_lowercase(), 0).0, KEY);
        assert_eq!(
            format_key_input(&format!("  {}\n", KEY.replace('-', " ")), 0).0,
            KEY
        );
        assert_eq!(format_key_input("FL1--AB--CD", 0).0, "FL1-ABCD");
    }

    #[test]
    fn a_typed_dash_is_ignored_and_never_doubles() {
        assert_eq!(format_key_input("FL1-ABCD--", 10).0, "FL1-ABCD-");
        assert_eq!(format_key_input("FL1--", 5).0, "FL1-");
        assert_eq!(format_key_input("FL1-AB-CD-E", 11).0, "FL1-ABCD-E");
    }

    #[test]
    fn extra_characters_past_the_end_are_dropped() {
        let long = format!("{KEY}XYZ");
        assert_eq!(format_key_input(&long, long.len()).0, KEY);
    }

    #[test]
    fn the_prefix_settles_after_the_letters_that_tell_them_apart() {
        assert_eq!(format_key_input("f", 1), ("F".into(), 1));
        assert_eq!(format_key_input("fl", 2), ("FL".into(), 2));
        assert_eq!(format_key_input("flr1abcde", 9).0, "FLR1-ABCD-E");
        assert_eq!(format_key_input("fl1abcde", 8).0, "FL1-ABCD-E");
    }

    #[test]
    fn characters_that_cannot_be_in_a_key_are_not_registered() {
        assert_eq!(format_key_input("", 0), (String::new(), 0));
        // Nothing but the prefix can start the field.
        assert_eq!(format_key_input("hello world", 5), (String::new(), 0));
        assert_eq!(format_key_input("x", 1), (String::new(), 0));
        assert_eq!(format_key_input("FX", 2), ("F".into(), 1));
        assert_eq!(format_key_input("FL2", 3), ("FL".into(), 2));
        // Inside the body only the key alphabet is kept; U and symbols are dropped.
        assert_eq!(format_key_input("FL1-AB!C@U#D", 12).0, "FL1-ABCD");
        assert_eq!(
            format_key_input("FL1-\u{e9}\u{1f512}AB.,;_/ABCD", 0).0,
            "FL1-ABAB-CD"
        );
        // I and L read as 1 and O as 0, like the parsers do.
        assert_eq!(format_key_input("FL1-ILO", 7).0, "FL1-110");
        assert_eq!(format_key_input("FLR1-ILOU", 9).0, "FLR1-110");
        // A pasted label before the key is dropped.
        assert_eq!(format_key_input("Secret Key: FL1-ABCD", 0).0, "FL1-ABCD");
    }

    #[test]
    fn a_caret_after_dropped_characters_stays_beside_its_character() {
        assert_eq!(format_key_input("FL1-AB!", 7), ("FL1-AB".into(), 6));
        assert_eq!(format_key_input("FL1-A!BCD", 6), ("FL1-ABCD".into(), 5));
    }

    #[test]
    fn the_caret_stays_next_to_its_character_on_mid_string_edits() {
        // Insert an X after "FL1-AB|CD" (caret after the inserted character, 7 chars in).
        let (t, c) = format_key_input("FL1-ABXCD", 7);
        assert_eq!(t, "FL1-ABXC-D");
        assert_eq!(c, 7);
        // A character inserted before a group boundary pushes the caret over the new dash.
        let (t, c) = format_key_input("FL1-ABCXD-EFGH", 8);
        assert_eq!(t, "FL1-ABCX-DEFG-H");
        assert_eq!(c, 8);
        // Deleting inside the text pulls later groups back and keeps the caret where it was.
        let (t, c) = format_key_input("FL1-AB-EFGH", 6);
        assert_eq!(t, "FL1-ABEF-GH");
        assert_eq!(c, 6);
        // A kept trailing dash puts the caret after it; a dropped one leaves it at the end.
        assert_eq!(format_key_input("FL1-ABCD-", 9).1, 9);
        assert_eq!(format_key_input("FL1-AB-", 7).1, 6);
        // A caret at 0 stays at 0 and one past the end is clamped.
        assert_eq!(format_key_input(KEY, 0).1, 0);
        assert_eq!(format_key_input(KEY, 999).1, KEY.len());
    }

    #[test]
    fn the_result_parses_as_the_key_it_was_made_from() {
        let sk = crate::SecretKey::random().unwrap();
        let plain = sk.format().replace('-', "").to_lowercase();
        let (shown, _) = format_key_input(&plain, plain.len());
        assert_eq!(shown, sk.format().as_str());
        assert!(crate::SecretKey::parse(&shown).is_ok());
        let rk = crate::RecoveryKey::random().unwrap();
        let plain = rk.format().replace('-', " ");
        let (shown, _) = format_key_input(&plain, 0);
        assert_eq!(shown, rk.format().as_str());
        assert!(crate::RecoveryKey::parse(&shown).is_ok());
    }

    #[test]
    fn a_pairing_code_gets_its_dashes_while_typed_and_pasted() {
        let code = "ABCD-EFGH-JKMN-PQRS-TVWX";
        let mut s = String::new();
        for c in code.chars().filter(|c| *c != '-') {
            s.push(c);
            s = format_invite_input(&s, s.chars().count()).0;
        }
        assert_eq!(s, code);
        assert_eq!(format_invite_input("abcdefghjkmnpqrstvwx", 20).0, code);
        assert_eq!(format_invite_input("ABCD EFGH-jkmn pqrs tvwx", 24).0, code);
    }

    #[test]
    fn a_pairing_code_has_no_dash_before_its_next_character_and_stops_at_twenty() {
        assert_eq!(format_invite_input("ABCD", 4), ("ABCD".to_string(), 4));
        assert_eq!(format_invite_input("ABCDE", 5), ("ABCD-E".to_string(), 6));
        assert_eq!(format_invite_input("ABCD-", 5), ("ABCD-".to_string(), 5));
        assert_eq!(
            format_invite_input("ABCDEFGHJKMNPQRSTVWXYZ", 22).0,
            "ABCD-EFGH-JKMN-PQRS-TVWX"
        );
        assert_eq!(format_invite_input("", 0), (String::new(), 0));
    }

    #[test]
    fn a_pairing_code_keeps_the_caret_beside_its_character() {
        // Typing a letter in the middle of "ABCD-EFGH": the caret follows it past the shifted dash.
        assert_eq!(
            format_invite_input("ABXCD-EFGH", 3),
            ("ABXC-DEFG-H".to_string(), 3)
        );
    }
}
