//! Splitting text into words, folding look-alike letters and light stemming (Russian, Ukrainian, English).

/// A word with its position in UTF-16 units, the way Java strings count.
#[derive(Clone, Debug, PartialEq)]
pub struct Word {
    pub text: String,
    pub start: usize,
    pub end: usize,
}

fn is_word_char(c: char) -> bool {
    c.is_alphanumeric() || matches!(c, '\'' | '’' | '@' | '$' | '*' | '_')
}

pub fn split(text: &str) -> Vec<Word> {
    let mut out = Vec::new();
    let (mut cur, mut start, mut pos) = (String::new(), 0, 0);
    let mut push = |cur: &mut String, start: usize, end: usize| {
        if cur.chars().any(char::is_alphanumeric) {
            out.push(Word { text: std::mem::take(cur), start, end });
        } else {
            cur.clear();
        }
    };
    for c in text.chars() {
        if is_word_char(c) {
            if cur.is_empty() {
                start = pos;
            }
            cur.push(c);
        } else if !cur.is_empty() {
            push(&mut cur, start, pos);
        }
        pos += c.len_utf16();
    }
    if !cur.is_empty() {
        push(&mut cur, start, pos);
    }
    out
}

pub fn lower(word: &str) -> String {
    word.chars().flat_map(char::to_lowercase).map(|c| if c == 'ё' { 'е' } else { c }).filter(|c| !matches!(c, '\'' | '’')).collect()
}

fn cyrillic(c: char) -> bool {
    matches!(c, '\u{0400}'..='\u{04FF}')
}

/// Lower case, with letters disguised as similar ones restored: "сп@м", "cпaм" and "спаааам" all become "спам".
pub fn fold(word: &str) -> String {
    let low = lower(word);
    let to_cyrillic = low.chars().any(cyrillic);
    let letters = low.chars().any(char::is_alphabetic);
    let mut out = String::with_capacity(low.len());
    let mut last = None;
    for c in low.chars() {
        let c = if to_cyrillic {
            match c {
                'a' | '@' => 'а',
                'b' => 'в',
                'c' | '$' => 'с',
                'e' => 'е',
                'h' => 'н',
                'k' => 'к',
                'm' => 'м',
                'o' | '0' => 'о',
                'p' => 'р',
                't' => 'т',
                'x' => 'х',
                'y' => 'у',
                '3' => 'з',
                '4' => 'ч',
                '6' => 'б',
                c => c,
            }
        } else if letters {
            match c {
                '@' => 'a',
                '$' | '5' => 's',
                '0' => 'o',
                '1' => 'i',
                '3' => 'e',
                c => c,
            }
        } else {
            c
        };
        if matches!(c, '*' | '_') {
            continue;
        }
        // letters only: 100 and 1000 are different numbers
        if last == Some(c) && c.is_alphabetic() {
            continue;
        }
        last = Some(c);
        out.push(c);
    }
    out
}

const ENDINGS_RU: &[&str] = &[
    "ировались", "ироваться", "ировать", "иями", "ями", "ами", "ого", "ему", "ому", "ыми", "ими", "ешь", "ишь", "ете", "ите", "ать", "ять", "еть", "ить", "уть", "ться", "тся",
    "ает", "яет", "ует", "ают", "яют", "уют", "ала", "яла", "ила", "ела", "али", "яли", "или", "ели", "ало", "ило", "ией", "иях", "иям", "ах", "ях", "ам", "ям", "ов", "ев", "ей", "ой", "ий", "ый",
    "ая", "яя", "ое", "ее", "ые", "ие", "ую", "юю", "ом", "ем", "им", "ым", "их", "ых", "ет", "ит", "ут", "ют", "ат", "ят", "ал", "ял", "ил", "ел", "ою", "ею", "ия", "ью", "ии", "ию",
    "і", "ї", "є", "а", "я", "о", "е", "ы", "и", "у", "ю", "ь", "й",
];
const ENDINGS_EN: &[&str] = &["ations", "ation", "ingly", "ments", "ment", "ness", "ings", "ing", "edly", "ies", "ied", "ers", "est", "ed", "es", "er", "ly", "s", "e", "y"];

/// Cuts an inflectional ending, always leaving at least three letters.
pub fn stem(word: &str) -> String {
    let count = word.chars().count();
    let endings = if word.chars().any(cyrillic) { ENDINGS_RU } else { ENDINGS_EN };
    for e in endings {
        if word.ends_with(e) && count >= e.chars().count() + 3 {
            return word[..word.len() - e.len()].to_string();
        }
    }
    word.to_string()
}

/// True when the words differ by at most one insertion, deletion, replacement or swap of neighbours.
pub fn one_typo(a: &str, b: &str) -> bool {
    let (a, b): (Vec<char>, Vec<char>) = (a.chars().collect(), b.chars().collect());
    if a.len().abs_diff(b.len()) > 1 {
        return false;
    }
    let head = a.iter().zip(&b).take_while(|(x, y)| x == y).count();
    let (ra, rb) = (&a[head..], &b[head..]);
    let tail = ra.iter().rev().zip(rb.iter().rev()).take_while(|(x, y)| x == y).count();
    let (ma, mb) = (&ra[..ra.len() - tail], &rb[..rb.len() - tail]);
    ma.len() <= 1 && mb.len() <= 1 || ma.len() == 2 && mb.len() == 2 && ma[0] == mb[1] && ma[1] == mb[0]
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn positions_are_utf16() {
        let w = split("😀 привет, мир");
        assert_eq!((w[0].start, w[0].end, w[1].start), (3, 9, 11));
    }

    #[test]
    fn folding() {
        assert_eq!(fold("СП@М"), "спам");
        assert_eq!(fold("cпaм"), "спам");
        assert_eq!(fold("спааам"), "спам");
        assert_eq!(fold("cr1pt0"), "cripto");
        assert_eq!(fold("1000"), "1000");
    }

    #[test]
    fn stems() {
        assert_eq!(stem("крипта"), stem("крипты"));
        assert_eq!(stem("ставками"), stem("ставки"));
        assert_eq!(stem("meetings"), stem("meeting"));
        assert_eq!(stem("дом"), "дом");
    }

    #[test]
    fn typos() {
        assert!(one_typo("реклама", "рклама") && one_typo("реклама", "релкама") && one_typo("cat", "cut") && one_typo("a", "a"));
        assert!(!one_typo("реклама", "рекорды") && !one_typo("cat", "dog"));
    }
}
