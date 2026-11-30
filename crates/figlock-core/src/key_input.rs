//! Live formatting of a Secret Key (`FL1-...`) or Recovery Key (`FLR1-...`) while it is typed or pasted.
//!
//! One implementation for every app (CLI, desktop, iPhone and iPad): the dash goes in after every four
//! characters, typed dashes and whitespace are ignored, case is folded, and the caret stays next to the
//! character it was next to. The text is only formatted here, never validated: `SecretKey::parse` and
//! `RecoveryKey::parse` still decide whether it is a key.

const PREFIXES: [(&str, usize); 2] = [("FLR1", 56), ("FL1", 32)];

fn is_separator(c: char) -> bool {
    c == '-' || c.is_whitespace()
}

/// The formatted text and where the caret goes in it. `caret` is a count of `char`s into `text` and is
/// clamped to its length; the returned caret is a count of `char`s into the returned text.
///
/// A dash is added only once a character follows it, and a typed trailing dash is kept only at a group
/// boundary (then the caret goes to the end), so Backspace over the end of the text always shortens it. Text that does not start like a key (after the first one or two letters settle it) is returned
/// untouched, apart from being left as typed, so nothing is ever mangled.
pub fn format_key_input(text: &str, caret: usize) -> (String, usize) {
    let mut chars: Vec<char> = Vec::new();
    let mut kept_before_caret = 0usize;
    for (i, c) in text.chars().enumerate() {
        if is_separator(c) {
            continue;
        }
        chars.push(c.to_ascii_uppercase());
        if i < caret {
            kept_before_caret += 1;
        }
    }

    let squashed: String = chars.iter().collect();
    // "F" and "FL" could still become either prefix.
    let undecided = squashed.len() < 3 && ["FLR1", "FL1"].iter().any(|p| p.starts_with(&squashed));
    let Some(&(prefix, body_len)) = PREFIXES.iter().find(|(p, _)| squashed.starts_with(p)) else {
        if undecided {
            return (squashed, kept_before_caret);
        }
        let caret = caret.min(text.chars().count());
        return (text.to_string(), caret);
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
    fn text_that_is_not_a_key_is_left_alone() {
        assert_eq!(
            format_key_input("hello world", 5),
            ("hello world".into(), 5)
        );
        assert_eq!(format_key_input("", 0), (String::new(), 0));
        assert_eq!(format_key_input("FL1-not-a-key", 99).0, "FL1-NOTA-KEY");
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
}
