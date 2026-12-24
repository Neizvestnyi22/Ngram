//! Finds prices in a message: "$1,299.99", "5к руб", "2 млн грн", "20 EUR".

#[derive(Debug, PartialEq)]
pub struct Price {
    pub start: usize,
    pub end: usize,
    pub amount: f64,
    pub code: &'static str,
}

const SIGNS: &[(char, &str)] = &[
    ('$', "USD"), ('€', "EUR"), ('₽', "RUB"), ('₴', "UAH"), ('£', "GBP"), ('¥', "JPY"), ('₸', "KZT"), ('₺', "TRY"), ('₹', "INR"), ('₩', "KRW"), ('₪', "ILS"), ('₾', "GEL"), ('₿', "BTC"), ('₫', "VND"),
    ('֏', "AMD"), ('₼', "AZN"),
];

/// Word beginnings: `true` when any ending may follow.
const NAMES: &[(&str, bool, &str)] = &[
    ("usd", false, "USD"), ("доллар", true, "USD"), ("долар", true, "USD"), ("бакс", true, "USD"), ("dollar", true, "USD"), ("bucks", false, "USD"), ("eur", false, "EUR"), ("евро", false, "EUR"), ("євро", false, "EUR"),
    ("euro", true, "EUR"), ("rub", false, "RUB"), ("руб", false, "RUB"), ("рубл", true, "RUB"), ("р", false, "RUB"), ("ruble", true, "RUB"), ("uah", false, "UAH"), ("грн", false, "UAH"), ("гривн", true, "UAH"),
    ("гривен", false, "UAH"), ("гривень", false, "UAH"), ("hryvnia", true, "UAH"), ("gbp", false, "GBP"), ("фунт", true, "GBP"), ("jpy", false, "JPY"), ("иен", true, "JPY"), ("cny", false, "CNY"), ("юан", true, "CNY"), ("yuan", true, "CNY"),
    ("kzt", false, "KZT"), ("тенге", false, "KZT"), ("тг", false, "KZT"), ("byn", false, "BYN"), ("pln", false, "PLN"), ("злот", true, "PLN"), ("zł", false, "PLN"), ("try", false, "TRY"), ("лир", true, "TRY"), ("chf", false, "CHF"),
    ("czk", false, "CZK"), ("inr", false, "INR"), ("gel", false, "GEL"), ("лари", false, "GEL"), ("amd", false, "AMD"), ("uzs", false, "UZS"), ("aed", false, "AED"), ("дирхам", true, "AED"), ("cad", false, "CAD"), ("aud", false, "AUD"),
    ("ton", false, "TON"), ("тон", false, "TON"), ("usdt", false, "USDT"), ("btc", false, "BTC"), ("биткоин", true, "BTC"), ("биткойн", true, "BTC"), ("eth", false, "ETH"),
];

const SCALES: &[(&str, f64)] = &[
    ("к", 1e3), ("k", 1e3), ("кк", 1e6), ("kk", 1e6), ("тыс", 1e3), ("тысяч", 1e3), ("тысячи", 1e3), ("тысяча", 1e3), ("тис", 1e3), ("тисяч", 1e3), ("тисячі", 1e3), ("m", 1e6), ("mln", 1e6), ("million", 1e6),
    ("млн", 1e6), ("миллион", 1e6), ("миллиона", 1e6), ("миллионов", 1e6), ("мільйон", 1e6), ("мільйона", 1e6), ("мільйонів", 1e6), ("млрд", 1e9), ("миллиард", 1e9), ("миллиарда", 1e9), ("миллиардов", 1e9), ("bn", 1e9), ("billion", 1e9),
];

fn sign(c: char) -> Option<&'static str> {
    SIGNS.iter().find(|s| s.0 == c).map(|s| s.1)
}

fn space(c: char) -> bool {
    matches!(c, ' ' | '\u{a0}' | '\u{202f}' | '\u{2009}')
}

fn name(word: &str) -> Option<&'static str> {
    NAMES.iter().find(|n| if n.1 { word.starts_with(n.0) && word.chars().count() <= n.0.chars().count() + 4 } else { word == n.0 }).map(|n| n.2)
}

struct Text {
    chars: Vec<char>,
    low: Vec<char>,
    at: Vec<usize>,
}

impl Text {
    fn get(&self, i: usize) -> Option<char> {
        self.chars.get(i).copied()
    }

    fn skip_space(&self, i: usize) -> usize {
        // one ordinary gap only, never across lines
        if self.get(i).is_some_and(space) { i + 1 } else { i }
    }

    fn word(&self, i: usize) -> (String, usize) {
        let end = (i..self.chars.len()).find(|&j| !self.chars[j].is_alphabetic()).unwrap_or(self.chars.len());
        (self.low[i..end].iter().collect(), end)
    }

    /// Reads a number that starts at a digit; understands "1 299,50", "1,299.50" and "1.299,50".
    fn number(&self, start: usize) -> Option<(f64, usize)> {
        let digits = |i: usize| (i..self.chars.len()).take_while(|&j| self.chars[j].is_ascii_digit()).count();
        let mut i = start + digits(start);
        let mut whole: String = self.chars[start..i].iter().collect();
        let mut fraction = String::new();
        let mut group = None;
        while let Some(c) = self.get(i) {
            let next = digits(i + 1);
            if !(matches!(c, '.' | ',' | '\'') || space(c)) || next == 0 {
                break;
            }
            let same_group = group.is_none_or(|g| g == c);
            // "0.500 BTC" is a fraction, "1.500 $" is a thousand and a half
            if next == 3 && whole.chars().count() <= 3 + 3 * usize::from(group.is_some()) * 4 && same_group && whole != "0" && (group.is_some() || whole.len() <= 3) {
                group = Some(c);
                whole.extend(&self.chars[i + 1..i + 4]);
                i += 4;
            } else if matches!(c, '.' | ',') {
                fraction = self.chars[i + 1..i + 1 + next].iter().collect();
                i += 1 + next;
                // dates, versions and addresses: 12.05.2026
                if matches!(self.get(i), Some('.' | ',')) && digits(i + 1) > 0 {
                    return None;
                }
                break;
            } else {
                break;
            }
        }
        if whole.len() > 15 {
            return None;
        }
        format!("{whole}.{fraction}0").parse().ok().map(|v| (v, i))
    }
}

pub fn find(text: &str) -> Vec<Price> {
    let chars: Vec<char> = text.chars().collect();
    let mut at = Vec::with_capacity(chars.len() + 1);
    let mut pos = 0;
    for c in &chars {
        at.push(pos);
        pos += c.len_utf16();
    }
    at.push(pos);
    let low = chars.iter().map(|c| c.to_lowercase().next().unwrap_or(*c)).collect();
    let t = Text { chars, low, at };
    let mut out = Vec::new();
    let mut i = 0;
    while i < t.chars.len() {
        if !t.chars[i].is_ascii_digit() {
            i += 1;
            continue;
        }
        let glued = i > 0 && (t.chars[i - 1].is_alphabetic() || matches!(t.chars[i - 1], '.' | ',' | '/' | '-' | '_' | '#' | ':') && i > 1 && t.chars[i - 2].is_alphanumeric());
        let Some((mut amount, mut end)) = t.number(i) else {
            i += (i..t.chars.len()).take_while(|&j| t.chars[j].is_ascii_digit() || matches!(t.chars[j], '.' | ',')).count();
            continue;
        };
        let number_end = end;
        let mut start = i;
        let mut code = None;
        if i > 0 {
            let before = if space(t.chars[i - 1]) && i > 1 { i - 2 } else { i - 1 };
            if let Some(c) = sign(t.chars[before]) {
                // "5$ 10": the sign belongs to the number before it
                if before == 0 || !t.chars[before - 1].is_ascii_digit() {
                    (code, start) = (Some(c), before);
                }
            }
        }
        let (word, after) = t.word(t.skip_space(end));
        if let Some(scale) = SCALES.iter().find(|s| s.0 == word) {
            // "5 m" alone is metres: a scale counts only next to a currency
            let dot = if t.get(after) == Some('.') { after + 1 } else { after };
            let next = t.skip_space(dot);
            let follows = t.get(next).and_then(sign).is_some() || name(&t.word(next).0).is_some();
            if follows || code.is_some() {
                amount *= scale.1;
                end = if follows { dot } else { after };
            }
        }
        if code.is_none() {
            let next = t.skip_space(end);
            if let Some(c) = t.get(next).and_then(sign) {
                (code, end) = (Some(c), next + 1);
            } else {
                let (word, after) = t.word(next);
                if let Some(c) = name(&word) {
                    if !(word == "р" && t.get(after) == Some('-')) {
                        (code, end) = (Some(c), after);
                    }
                }
            }
        }
        match code {
            Some(code) if !glued && amount > 0.0 => {
                out.push(Price { start: t.at[start], end: t.at[end], amount, code });
                i = end;
            }
            _ => i = number_end,
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn all(text: &str) -> Vec<(String, f64, &'static str)> {
        let units: Vec<u16> = text.encode_utf16().collect();
        find(text).into_iter().map(|p| (String::from_utf16_lossy(&units[p.start..p.end]), p.amount, p.code)).collect()
    }

    fn one(text: &str, part: &str, amount: f64, code: &'static str) {
        assert_eq!(all(text), [(part.to_string(), amount, code)], "{text}");
    }

    #[test]
    fn formats() {
        one("стоит $1,299.99 всего", "$1,299.99", 1299.99, "USD");
        one("цена 1 299 ₽", "1 299 ₽", 1299.0, "RUB");
        one("за 1.299,50 €", "1.299,50 €", 1299.5, "EUR");
        one("20 EUR", "20 EUR", 20.0, "EUR");
        one("дай 100 рублей", "100 рублей", 100.0, "RUB");
        one("1 250 000 грн", "1 250 000 грн", 1250000.0, "UAH");
        one("0.500 BTC", "0.500 BTC", 0.5, "BTC");
        one("😀 15 баксов", "15 баксов", 15.0, "USD");
        one("500р.", "500р", 500.0, "RUB");
    }

    #[test]
    fn scales() {
        one("5к руб", "5к руб", 5000.0, "RUB");
        one("2 млн грн", "2 млн грн", 2e6, "UAH");
        one("1,5 тыс. тенге", "1,5 тыс. тенге", 1500.0, "KZT");
        one("$3k", "$3k", 3000.0, "USD");
        one("$1.5 million", "$1.5 million", 1.5e6, "USD");
    }

    #[test]
    fn not_prices() {
        for t in ["12.05.2026", "в 15:30", "+380 50 123 45 67", "версия 1.2.3", "5 m", "100", "комната 12", "abc100 usd", "10 рисунков", "5 тонн", "try 3 times", ""] {
            assert!(all(t).is_empty(), "{t}: {:?}", all(t));
        }
    }

    #[test]
    fn several() {
        assert_eq!(all("было $50, стало 40 евро").len(), 2);
        assert_eq!(all("5$ 10$").iter().map(|p| p.1).collect::<Vec<_>>(), [5.0, 10.0]);
    }
}
