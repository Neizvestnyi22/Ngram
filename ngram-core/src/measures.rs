//! Finds measures and times with a time zone in a message: "8 miles", "72°F", "5 ft 10 in", "3 PM EST", "21:00 МСК".

#[derive(Debug, PartialEq)]
pub struct Found {
    /// In UTF-16 units, as Java counts.
    pub start: usize,
    pub end: usize,
    /// The unit, or "@" and the zone; a time is counted in minutes from midnight.
    pub amount: f64,
    pub unit: String,
}

const UNITS: &[(&str, &str)] = &[
    ("mile", "mi"), ("miles", "mi"), ("миля", "mi"), ("мили", "mi"), ("миль", "mi"), ("ft", "ft"), ("feet", "ft"), ("foot", "ft"),
    ("фут", "ft"), ("фута", "ft"), ("футов", "ft"), ("фути", "ft"), ("футів", "ft"), ("yard", "yd"), ("yards", "yd"), ("inch", "in"),
    ("inches", "in"), ("дюйм", "in"), ("дюйма", "in"), ("дюймов", "in"), ("дюйми", "in"), ("дюймів", "in"), ("lb", "lb"), ("lbs", "lb"),
    ("pounds", "lb"), ("oz", "oz"), ("ounce", "oz"), ("ounces", "oz"), ("унция", "oz"), ("унции", "oz"), ("унций", "oz"), ("унції", "oz"),
    ("унцій", "oz"), ("gallon", "gal"), ("gallons", "gal"), ("галлон", "gal"), ("галлона", "gal"), ("галлонов", "gal"), ("mph", "mph"),
    ("km", "km"), ("км", "km"), ("cm", "cm"), ("см", "cm"), ("kg", "kg"), ("кг", "kg"), ("litres", "l"), ("liters", "l"), ("литров", "l"),
    ("литра", "l"), ("літрів", "l"), ("літри", "l"),
];

/// Written in capitals only: "et" and "pt" are ordinary words.
const ZONES: &[(&str, &str)] = &[
    ("EST", "America/New_York"), ("EDT", "America/New_York"), ("ET", "America/New_York"), ("CST", "America/Chicago"), ("CDT", "America/Chicago"),
    ("CT", "America/Chicago"), ("MST", "America/Denver"), ("MDT", "America/Denver"), ("PST", "America/Los_Angeles"), ("PDT", "America/Los_Angeles"),
    ("PT", "America/Los_Angeles"), ("GMT", "GMT"), ("UTC", "GMT"), ("BST", "Europe/London"), ("CET", "Europe/Berlin"), ("CEST", "Europe/Berlin"),
    ("EET", "Europe/Kiev"), ("EEST", "Europe/Kiev"), ("MSK", "Europe/Moscow"), ("IST", "Asia/Kolkata"), ("JST", "Asia/Tokyo"), ("KST", "Asia/Seoul"),
    ("AEST", "Australia/Sydney"), ("AEDT", "Australia/Sydney"),
];

/// After "по" or alone, in any letters.
const PLACES: &[(&str, &str)] = &[
    ("мск", "Europe/Moscow"), ("москве", "Europe/Moscow"), ("московскому", "Europe/Moscow"), ("киеву", "Europe/Kiev"), ("києву", "Europe/Kiev"),
    ("києвом", "Europe/Kiev"), ("киевскому", "Europe/Kiev"), ("київським", "Europe/Kiev"), ("минску", "Europe/Minsk"), ("астане", "Asia/Almaty"),
    ("ташкенту", "Asia/Tashkent"), ("гринвичу", "GMT"), ("берлину", "Europe/Berlin"), ("лондону", "Europe/London"),
];

struct Text {
    chars: Vec<char>,
    at: Vec<usize>,
}

impl Text {
    fn new(text: &str) -> Text {
        let chars: Vec<char> = text.chars().collect();
        let mut at = Vec::with_capacity(chars.len() + 1);
        let mut pos = 0;
        for c in &chars {
            at.push(pos);
            pos += c.len_utf16();
        }
        at.push(pos);
        Text { chars, at }
    }

    fn get(&self, i: usize) -> Option<char> {
        self.chars.get(i).copied()
    }

    /// One gap only, never across lines.
    fn gap(&self, i: usize) -> usize {
        i + usize::from(matches!(self.get(i), Some(' ' | '\u{a0}' | '\u{202f}' | '\u{2009}')))
    }

    fn word(&self, i: usize) -> (String, usize) {
        let end = (i..self.chars.len()).find(|&j| !self.chars[j].is_alphabetic()).unwrap_or(self.chars.len());
        (self.chars[i.min(end)..end].iter().collect(), end)
    }

    fn digits(&self, i: usize) -> usize {
        (i..self.chars.len()).take_while(|&j| self.chars[j].is_ascii_digit()).count()
    }

    fn whole(&self, i: usize, count: usize) -> Option<u32> {
        self.chars[i..i + count].iter().collect::<String>().parse().ok()
    }

    /// "1,200", "3.5", "3,5".
    fn number(&self, start: usize) -> Option<(f64, usize)> {
        let mut end = start + self.digits(start);
        let mut text: String = self.chars[start..end].iter().collect();
        while self.get(end) == Some(',') && self.digits(end + 1) == 3 && text.len() <= 6 && !text.starts_with('0') {
            text.extend(&self.chars[end + 1..end + 4]);
            end += 4;
        }
        if matches!(self.get(end), Some('.' | ',')) {
            let count = self.digits(end + 1);
            if count > 0 {
                text.push('.');
                text.extend(&self.chars[end + 1..end + 1 + count]);
                end += 1 + count;
                // versions and dates
                if matches!(self.get(end), Some('.' | ',')) && self.digits(end + 1) > 0 {
                    return None;
                }
            }
        }
        text.parse().ok().map(|n| (n, end))
    }

    /// "3 PM EST", "21:00 МСК", "9.30 по Киеву", "18:00 UTC+3".
    fn time(&self, start: usize) -> Option<(f64, usize, String)> {
        let count = self.digits(start);
        if count > 2 {
            return None;
        }
        let mut hour = self.whole(start, count)?;
        let mut minute = 0;
        let mut end = start + count;
        let full = matches!(self.get(end), Some(':' | '.')) && self.digits(end + 1) == 2;
        if full {
            minute = self.whole(end + 1, 2)?;
            end += 3;
        }
        let (half, after) = self.word(self.gap(end));
        match half.to_ascii_lowercase().as_str() {
            half @ ("am" | "pm") if (1..=12).contains(&hour) => {
                hour = hour % 12 + if half == "pm" { 12 } else { 0 };
                end = after;
            }
            // "3 EST" says too little
            _ if !full => return None,
            _ => {}
        }
        if hour > 23 || minute > 59 {
            return None;
        }
        let (mut word, mut after) = self.word(self.gap(end));
        if matches!(word.to_lowercase().as_str(), "по" | "за") {
            (word, after) = self.word(self.gap(after));
        }
        let mut zone = match ZONES.iter().find(|z| z.0 == word) {
            Some(z) => z.1.to_string(),
            None => PLACES.iter().find(|p| p.0 == word.to_lowercase())?.1.to_string(),
        };
        if zone == "GMT" {
            if let Some(sign @ ('+' | '-' | '−')) = self.get(after) {
                let count = self.digits(after + 1);
                if (1..=2).contains(&count) {
                    let shift = self.whole(after + 1, count)?;
                    if shift > 14 {
                        return None;
                    }
                    zone = format!("GMT{}{shift}", if sign == '+' { '+' } else { '-' });
                    after += 1 + count;
                    if self.get(after) == Some(':') && self.digits(after + 1) == 2 {
                        zone = format!("{zone}:{:02}", self.whole(after + 1, 2)?);
                        after += 3;
                    }
                }
            }
        }
        if self.get(after).is_some_and(|c| c.is_ascii_digit()) {
            return None;
        }
        Some((f64::from(hour * 60 + minute), after, format!("@{zone}")))
    }

    fn measure(&self, start: usize) -> Option<(f64, usize, String)> {
        let (amount, end) = self.number(start)?;
        let next = self.gap(end);
        if matches!(self.get(next), Some('°' | 'º')) {
            let (word, after) = self.word(self.gap(next + 1));
            // the Cyrillic letter looks the same
            let unit = match word.as_str() {
                "F" | "f" => "F",
                "C" | "c" | "С" | "с" => "C",
                _ => return None,
            };
            return Some((amount, after, unit.into()));
        }
        // 5'10"
        if end == next && matches!(self.get(next), Some('\'' | '’' | '′')) && amount < 9.0 && amount.fract() == 0.0 {
            let count = self.digits(next + 1);
            let after = next + 1 + count;
            if (1..=2).contains(&count) && matches!(self.get(after), Some('"' | '”' | '″')) {
                let inches = self.whole(next + 1, count)?;
                return (inches < 12).then(|| (amount * 12.0 + f64::from(inches), after + 1, "in".into()));
            }
            return None;
        }
        let (word, after) = self.word(next);
        let low = word.to_lowercase();
        let unit = UNITS.iter().find(|u| u.0 == low)?.1;
        if self.get(after).is_some_and(|c| c.is_ascii_digit() || c == '_') {
            return None;
        }
        if unit == "km" && self.get(after) == Some('/') {
            let (hour, last) = self.word(after + 1);
            if matches!(hour.to_lowercase().as_str(), "h" | "ч" | "год") {
                return Some((amount, last, "kmh".into()));
            }
            return None;
        }
        if unit == "ft" {
            let more = self.gap(after);
            if self.digits(more) > 0 {
                if let Some((inches, last)) = self.number(more) {
                    let (word, last) = self.word(self.gap(last));
                    if inches < 12.0 && (word == "in" || UNITS.iter().any(|u| u.1 == "in" && u.0 == word.to_lowercase())) {
                        return Some((amount * 12.0 + inches, last, "in".into()));
                    }
                }
            }
        }
        Some((amount, after, unit.into()))
    }
}

pub fn find(text: &str) -> Vec<Found> {
    let t = Text::new(text);
    let mut out = Vec::new();
    let mut i = 0;
    while i < t.chars.len() {
        if !t.chars[i].is_ascii_digit() {
            i += 1;
            continue;
        }
        let before = i.checked_sub(1).map(|b| t.chars[b]);
        // a part of a word, a date, an address or a range
        let glued = before.is_some_and(|c| c.is_alphanumeric() || matches!(c, '_' | '/' | ':' | '.' | ',' | '#' | '@' | '+' | '$' | '€' | '£'));
        let found = if glued { None } else { t.time(i).or_else(|| t.measure(i)) };
        let Some((mut amount, end, unit)) = found else {
            i += (i..t.chars.len()).take_while(|&j| t.chars[j].is_ascii_digit() || matches!(t.chars[j], '.' | ',' | ':')).count();
            continue;
        };
        let mut start = i;
        if matches!(unit.as_str(), "F" | "C") && matches!(before, Some('-' | '−' | '–')) && (i < 2 || t.chars[i - 2].is_whitespace()) {
            amount = -amount;
            start -= 1;
        }
        out.push(Found { start: t.at[start], end: t.at[end], amount, unit });
        i = end;
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn all(text: &str) -> Vec<(String, f64, String)> {
        let units: Vec<u16> = text.encode_utf16().collect();
        find(text).into_iter().map(|f| (String::from_utf16_lossy(&units[f.start..f.end]), f.amount, f.unit)).collect()
    }

    fn one(text: &str, part: &str, amount: f64, unit: &str) {
        assert_eq!(all(text), [(part.to_string(), amount, unit.to_string())], "{text}");
    }

    #[test]
    fn measures() {
        one("about 8 miles away", "8 miles", 8.0, "mi");
        one("it is 72°F here", "72°F", 72.0, "F");
        one("ночью -40 °F!", "-40 °F", -40.0, "F");
        one("10-15°С днём", "15°С", 15.0, "C");
        one("he is 5'10\" tall", "5'10\"", 70.0, "in");
        one("5 ft 10 in tall", "5 ft 10 in", 70.0, "in");
        one("5 ft and more", "5 ft", 5.0, "ft");
        one("1,200 lbs", "1,200 lbs", 1200.0, "lb");
        one("3,5 мили", "3,5 мили", 3.5, "mi");
        one("🚗 65 mph", "65 mph", 65.0, "mph");
        one("90 км/ч", "90 км/ч", 90.0, "kmh");
    }

    #[test]
    fn times() {
        one("Call at 3 PM EST?", "3 PM EST", 900.0, "@America/New_York");
        one("12am PT", "12am PT", 0.0, "@America/Los_Angeles");
        one("в 21:00 МСК", "21:00 МСК", 1260.0, "@Europe/Moscow");
        one("о 9.30 за Києвом", "9.30 за Києвом", 570.0, "@Europe/Kiev");
        one("18:00 по Москве", "18:00 по Москве", 1080.0, "@Europe/Moscow");
        one("18:00 UTC+3", "18:00 UTC+3", 1080.0, "@GMT+3");
        one("18:00 GMT-3:30.", "18:00 GMT-3:30", 1080.0, "@GMT-3:30");
    }

    #[test]
    fn nothing() {
        for text in [
            "", "3 EST", "25:00 MSK", "13 pm EST", "21:00", "5 et 6", "10:30 et puis", "v1.2.3 miles", "a5 miles", "$5 pounds", "8 milestones", "5'10", "12.05.2026 kg", "1/2 mile",
            "5 minutes", "100 км/c", "18:00 UTC+99",
        ] {
            assert_eq!(all(text), [], "{text}");
        }
    }

    #[test]
    fn never_fails() {
        let parts = ["5", "'", "\"", "°", "F", " ", "ft", "10", ":", "pm", "UTC", "+", "-", "по", "🚗", ".", ",", "\n"];
        let mut seed = 7usize;
        for _ in 0..20_000 {
            let mut text = String::new();
            for _ in 0..8 {
                seed = seed.wrapping_mul(1_103_515_245).wrapping_add(12_345);
                text += parts[(seed >> 16) % parts.len()];
            }
            let count = text.encode_utf16().count();
            assert!(find(&text).iter().all(|f| f.start < f.end && f.end <= count), "{text}");
        }
    }
}
