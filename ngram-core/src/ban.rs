//! Word Ban: finds banned words and phrases in a message.

use crate::words::{fold, one_typo, split, stem, Word};

pub struct Rule {
    words: Vec<String>,
    similar: bool,
}

impl Rule {
    pub fn new(phrase: &str, similar: bool) -> Rule {
        let words = split(phrase).iter().map(|w| fold(&w.text)).filter(|w| !w.is_empty()).map(|w| if similar { stem(&w) } else { w }).collect();
        Rule { words, similar }
    }

    fn word_matches(&self, banned: &str, word: &str) -> bool {
        if !self.similar {
            return banned == word;
        }
        let s = stem(word);
        // short words get no typo tolerance: "кот" must not ban "кит"
        s == banned || banned.chars().count() >= 5 && one_typo(banned, &s) || banned.chars().count() >= 6 && word.starts_with(banned)
    }
}

/// Letters written apart ("с п а м", "с.п.а.м") joined into one word.
fn spaced(words: &[Word]) -> Vec<Word> {
    let mut out = Vec::new();
    let mut i = 0;
    while i < words.len() {
        let mut j = i;
        while j < words.len() && words[j].text.chars().count() == 1 && (j == i || words[j].start - words[j - 1].end <= 2) {
            j += 1;
        }
        if j - i >= 3 {
            out.push(Word { text: words[i..j].iter().map(|w| w.text.as_str()).collect(), start: words[i].start, end: words[j - 1].end });
        }
        i = j.max(i + 1);
    }
    out
}

/// Merged, ordered ranges (UTF-16) that the rules ban.
pub fn find(text: &str, rules: &[Rule]) -> Vec<(usize, usize)> {
    let plain = split(text);
    let folded: Vec<String> = plain.iter().map(|w| fold(&w.text)).collect();
    let apart = spaced(&plain);
    let mut found = Vec::new();
    for rule in rules.iter().filter(|r| !r.words.is_empty()) {
        for (i, group) in folded.windows(rule.words.len()).enumerate() {
            if group.iter().zip(&rule.words).all(|(w, b)| rule.word_matches(b, w)) {
                found.push((plain[i].start, plain[i + rule.words.len() - 1].end));
            }
        }
        if let [banned] = rule.words.as_slice() {
            found.extend(apart.iter().filter(|w| rule.word_matches(banned, &fold(&w.text))).map(|w| (w.start, w.end)));
        }
    }
    found.sort_unstable();
    let mut out: Vec<(usize, usize)> = Vec::new();
    for (s, e) in found {
        match out.last_mut() {
            Some(last) if s <= last.1 => last.1 = last.1.max(e),
            _ => out.push((s, e)),
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn hit(text: &str, word: &str, similar: bool) -> Vec<String> {
        let units: Vec<u16> = text.encode_utf16().collect();
        find(text, &[Rule::new(word, similar)]).into_iter().map(|(s, e)| String::from_utf16_lossy(&units[s..e])).collect()
    }

    #[test]
    fn exact() {
        assert_eq!(hit("Опять СПАМ, спам!", "спам", false), ["СПАМ", "спам"]);
        assert!(hit("спамер пришёл", "спам", false).is_empty());
        assert_eq!(hit("Buy crypto now", "Crypto", false), ["crypto"]);
    }

    #[test]
    fn disguised() {
        assert_eq!(hit("тут сп@м и cпaм", "спам", false), ["сп@м", "cпaм"]);
        assert_eq!(hit("это с п а м да", "спам", false), ["с п а м"]);
        assert_eq!(hit("это с.п.а.м", "спам", false), ["с.п.а.м"]);
    }

    #[test]
    fn similar() {
        assert_eq!(hit("новая крипта и крипту", "крипта", true), ["крипта", "крипту"]);
        assert_eq!(hit("рекламой завалили", "реклама", true), ["рекламой"]);
        assert!(hit("кит плывёт", "кот", true).is_empty());
    }

    #[test]
    fn phrases_and_merging() {
        assert_eq!(hit("доброе утро всем", "доброе утро", false), ["доброе утро"]);
        assert!(hit("утро доброе", "доброе утро", false).is_empty());
        let rules = [Rule::new("доброе утро", false), Rule::new("утро всем", false)];
        assert_eq!(find("доброе утро всем", &rules), [(0, 16)]);
    }

    #[test]
    fn empty_rule_bans_nothing() {
        assert!(hit("всё", "", true).is_empty() && hit("!!!", "...", false).is_empty());
    }
}
