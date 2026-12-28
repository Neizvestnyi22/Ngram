//! Where a web address really leads, and what in it only serves to follow the reader.

/// The address pretends to be another site by a name before "@".
pub const NAME_BEFORE: u32 = 1;
/// Numbers instead of a name.
pub const NUMBERS: u32 = 2;
/// Letters of different alphabets inside one word.
pub const MIXED: u32 = 4;
/// Looks like a well-known site and is not it.
pub const LOOKALIKE: u32 = 8;
/// Loads a program at once.
pub const PROGRAM: u32 = 16;
/// Leads somewhere else, and where is not seen from here.
pub const SHORT: u32 = 32;
/// Everything sent there can be read on the way.
pub const OPEN: u32 = 64;

#[derive(Debug, PartialEq, Default)]
pub struct Link {
    /// As a person reads it: letters, not "xn--".
    pub host: String,
    /// The part somebody had to register.
    pub domain: String,
    pub signs: u32,
    /// The known site it looks like.
    pub like: String,
    /// Without marks for following; the same as the given one when there are none.
    pub clean: String,
}

const DOUBLE: &[&str] = &[
    "co.uk", "org.uk", "ac.uk", "gov.uk", "com.ua", "in.ua", "org.ua", "net.ua", "gov.ua", "edu.ua", "kiev.ua", "kyiv.ua", "lviv.ua", "com.ru", "org.ru", "msk.ru", "spb.ru", "com.by", "com.kz", "com.tr",
    "com.br", "com.au", "co.jp", "co.kr", "co.in", "com.cn", "com.hk", "com.tw", "com.sg", "com.pl", "com.mx", "com.ar", "co.za", "co.il", "com.de", "com.es", "github.io", "web.app", "vercel.app",
    "netlify.app", "pages.dev", "workers.dev", "blogspot.com", "herokuapp.com", "firebaseapp.com", "ngrok.io", "ngrok-free.app",
];

const KNOWN: &[&str] = &[
    "telegram.org", "t.me", "telegram.me", "fragment.com", "google.com", "youtube.com", "gmail.com", "apple.com", "icloud.com", "microsoft.com", "live.com", "github.com", "paypal.com", "binance.com", "bybit.com",
    "okx.com", "coinbase.com", "metamask.io", "tonkeeper.com", "ton.org", "steamcommunity.com", "steampowered.com", "discord.com", "instagram.com", "facebook.com", "whatsapp.com", "twitter.com", "tiktok.com",
    "netflix.com", "spotify.com", "amazon.com", "aliexpress.com", "ebay.com", "roblox.com", "epicgames.com", "twitch.tv", "privatbank.ua", "monobank.ua", "diia.gov.ua", "olx.ua", "rozetka.com.ua", "novaposhta.ua",
    "vk.com", "yandex.ru", "sberbank.ru", "tbank.ru", "gosuslugi.ru", "avito.ru", "ozon.ru", "wildberries.ru", "mail.ru", "allegro.pl", "revolut.com", "wise.com", "openai.com", "claude.ai",
];

/// Own sites of the known ones, under other endings or names.
const FRIENDS: &[&str] = &["telegram.dog", "telegram.dev", "telesco.pe", "google", "youtu.be", "goo.gl", "x.com", "fb.com", "amazon", "ebay", "github.io", "steam.tv"];

const SHORTENERS: &[&str] = &[
    "bit.ly", "goo.gl", "tinyurl.com", "t.co", "ow.ly", "is.gd", "buff.ly", "cutt.ly", "rb.gy", "clck.ru", "vk.cc", "shorturl.at", "tiny.cc", "u.to", "qps.ru", "s.id", "surl.li", "rebrand.ly", "bit.do", "v.gd",
    "t.ly", "lnkd.in", "trib.al", "dlvr.it", "short.io", "goo.su", "kutt.it", "grabify.link", "iplogger.org",
];

const MARKS: &[&str] = &[
    "fbclid", "gclid", "gclsrc", "dclid", "wbraid", "gbraid", "yclid", "ysclid", "ymclid", "msclkid", "igshid", "igsh", "ttclid", "twclid", "li_fat_id", "mc_cid", "mc_eid", "_hsenc", "_hsmi", "mkt_tok", "vero_id",
    "oly_anon_id", "oly_enc_id", "rb_clickid", "s_cid", "wickedid", "srsltid", "epik", "_openstat", "spm", "scm", "ref_src", "ref_url", "cvid", "oicd", "_branch_match_id", "guccounter", "guce_referrer", "guce_referrer_sig",
];
/// These mean something elsewhere, so they go only from the sites named.
const MARKS_OF: &[(&str, &[&str])] = &[
    ("youtube.com", &["si", "feature", "pp"]),
    ("youtu.be", &["si", "feature"]),
    ("spotify.com", &["si", "context"]),
    ("tiktok.com", &["_t", "_r", "is_from_webapp", "sender_device", "web_id"]),
    ("x.com", &["s", "t"]),
    ("twitter.com", &["s", "t"]),
    ("aliexpress.com", &["pdp_npi", "algo_pvid", "algo_exp_id", "aff_fcid", "aff_fsk", "aff_platform", "sk", "aff_trace_key", "terminal_id"]),
    ("instagram.com", &["utm_source", "igshid"]),
];

const PROGRAMS: &[&str] = &[".apk", ".xapk", ".apks", ".exe", ".msi", ".scr", ".bat", ".cmd", ".jar", ".vbs", ".ps1", ".dmg", ".pkg"];

pub fn look(address: &str) -> Option<Link> {
    let (scheme, rest) = address.trim().split_once("://")?;
    let scheme = scheme.to_ascii_lowercase();
    if scheme != "http" && scheme != "https" {
        return None;
    }
    let end = rest.find(['/', '?', '#', '\\']).unwrap_or(rest.len());
    let (authority, tail) = rest.split_at(end);
    let (name, place) = match authority.rsplit_once('@') {
        Some((name, place)) => (Some(name), place),
        None => (None, authority),
    };
    let numeric6 = place.starts_with('[');
    let bare = if numeric6 { place.split(']').next().unwrap_or("").trim_start_matches('[') } else { place.split(':').next().unwrap_or("") };
    let host: String = bare.trim_end_matches('.').to_lowercase().split('.').map(readable).collect::<Vec<_>>().join(".");
    if host.is_empty() {
        return None;
    }
    let mut signs = 0;
    if name.is_some() {
        signs |= NAME_BEFORE;
    }
    if scheme == "http" {
        signs |= OPEN;
    }
    let numbers = numeric6 || host.split('.').all(|p| !p.is_empty() && p.bytes().all(|b| b.is_ascii_digit())) || (host.starts_with("0x") && !host.contains('.'));
    let domain = if numbers { host.clone() } else { registered(&host) };
    let mut like = String::new();
    if numbers {
        signs |= NUMBERS;
    } else {
        if host.split('.').any(mixed) {
            signs |= MIXED;
        }
        if let Some(known) = resembles(&host, &domain) {
            signs |= LOOKALIKE;
            like = known.to_string();
        }
        if SHORTENERS.contains(&domain.as_str()) {
            signs |= SHORT;
        }
    }
    let path = tail.split(['?', '#']).next().unwrap_or("").to_lowercase();
    if PROGRAMS.iter().any(|p| path.ends_with(p)) {
        signs |= PROGRAM;
    }
    Some(Link { clean: clean(address.trim(), &domain), host, domain, signs, like })
}

/// The same address without the marks that only tell who has come from where.
fn clean(address: &str, domain: &str) -> String {
    let (page, anchor) = match address.split_once('#') {
        Some((page, anchor)) => (page, Some(anchor)),
        None => (address, None),
    };
    let Some((page, query)) = page.split_once('?') else { return address.to_string() };
    let own = MARKS_OF.iter().find(|(d, _)| *d == domain).map_or(&[][..], |(_, m)| m);
    let kept: Vec<&str> = query
        .split('&')
        .filter(|part| {
            let key = part.split('=').next().unwrap_or("").to_ascii_lowercase();
            !(key.starts_with("utm_") || MARKS.contains(&key.as_str()) || own.contains(&key.as_str()))
        })
        .collect();
    if kept.len() == query.split('&').count() {
        return address.to_string();
    }
    let mut out = page.to_string();
    if !kept.is_empty() {
        out.push('?');
        out.push_str(&kept.join("&"));
    }
    if let Some(anchor) = anchor {
        out.push('#');
        out.push_str(anchor);
    }
    out
}

fn registered(host: &str) -> String {
    let labels: Vec<&str> = host.split('.').collect();
    let tail = |n: usize| labels[labels.len().saturating_sub(n)..].join(".");
    if labels.len() > 2 && DOUBLE.contains(&tail(2).as_str()) { tail(3) } else { tail(2) }
}

/// "xn--…" as the letters it stands for.
fn readable(label: &str) -> String {
    label.strip_prefix("xn--").and_then(decode).unwrap_or_else(|| label.to_string())
}

/// RFC 3492.
fn decode(input: &str) -> Option<String> {
    let (mut out, tail): (Vec<char>, &str) = match input.rfind('-') {
        Some(at) => (input[..at].chars().collect(), &input[at + 1..]),
        None => (Vec::new(), input),
    };
    let (mut n, mut i, mut bias) = (128u32, 0u32, 72u32);
    let mut bytes = tail.bytes();
    let mut first = true;
    while bytes.len() > 0 {
        let (before, mut weight, mut k) = (i, 1u32, 36u32);
        loop {
            let digit = match bytes.next()? {
                b @ b'a'..=b'z' => (b - b'a') as u32,
                b @ b'0'..=b'9' => (b - b'0') as u32 + 26,
                _ => return None,
            };
            i = i.checked_add(digit.checked_mul(weight)?)?;
            let t = if k <= bias { 1 } else if k >= bias + 26 { 26 } else { k - bias };
            if digit < t {
                break;
            }
            weight = weight.checked_mul(36 - t)?;
            k += 36;
        }
        let count = out.len() as u32 + 1;
        let mut delta = if first { (i - before) / 700 } else { (i - before) / 2 };
        first = false;
        delta += delta / count;
        let mut steps = 0;
        while delta > 455 {
            delta /= 35;
            steps += 36;
        }
        bias = steps + 36 * delta / (delta + 38);
        n = n.checked_add(i / count)?;
        i %= count;
        out.insert(i as usize, char::from_u32(n)?);
        i += 1;
    }
    Some(out.into_iter().collect())
}

#[derive(PartialEq, Clone, Copy)]
enum Script {
    Latin,
    Cyrillic,
    Greek,
}

fn script(c: char) -> Option<Script> {
    match c as u32 {
        0x61..=0x7a | 0xc0..=0x24f | 0x1e00..=0x1eff => Some(Script::Latin),
        0x400..=0x52f => Some(Script::Cyrillic),
        0x370..=0x3ff => Some(Script::Greek),
        _ => None,
    }
}

fn mixed(label: &str) -> bool {
    let mut seen = None;
    label.chars().filter_map(script).any(|s| *seen.get_or_insert(s) != s)
}

/// What the eye takes the letters for.
fn skeleton(text: &str) -> String {
    let plain: String = text
        .chars()
        .filter(|c| *c != '-')
        .map(|c| match c {
            'а' | 'à' | 'á' | 'â' | 'ã' | 'ä' | 'å' | 'ā' | 'ą' | 'α' => 'a',
            'в' | 'ь' => 'b',
            'с' | 'ç' | 'ć' | 'č' => 'c',
            'ԁ' => 'd',
            'е' | 'ё' | 'è' | 'é' | 'ê' | 'ë' | 'ē' | 'ę' | 'ė' | 'є' => 'e',
            'ɡ' | 'ğ' | 'ģ' => 'g',
            'н' | 'һ' => 'h',
            'і' | 'ї' | 'ì' | 'í' | 'î' | 'ï' | 'ī' | 'ı' | '1' | 'l' | 'ł' | 'ӏ' | '|' => 'i',
            'ј' => 'j',
            'к' | 'κ' => 'k',
            'м' => 'm',
            'п' | 'ñ' | 'ń' | 'η' => 'n',
            'о' | '0' | 'ò' | 'ó' | 'ô' | 'õ' | 'ö' | 'ø' | 'ō' | 'ο' => 'o',
            'р' | 'ρ' => 'p',
            'ѕ' | 'ś' | 'š' | 'ş' | '5' => 's',
            'т' | 'τ' => 't',
            'ù' | 'ú' | 'û' | 'ü' | 'ū' | 'υ' => 'u',
            'ν' => 'v',
            'ѡ' | 'ω' => 'w',
            'х' | 'χ' => 'x',
            'у' | 'ý' | 'ÿ' | 'γ' => 'y',
            'ź' | 'ż' | 'ž' => 'z',
            c => c,
        })
        .collect();
    plain.replace("rn", "m").replace("vv", "w")
}

fn resembles(host: &str, domain: &str) -> Option<&'static str> {
    if KNOWN.contains(&domain) || KNOWN.contains(&host) || FRIENDS.contains(&domain) {
        return None;
    }
    let name = domain.split('.').next().unwrap_or("");
    if FRIENDS.contains(&name) {
        return None;
    }
    let (seen, whole) = (skeleton(name), format!(".{host}."));
    KNOWN.iter().copied().find(|known| {
        let own = known.split('.').next().unwrap_or("");
        // "telegram.org.example.com": the real name stands where it means nothing
        if known.len() > 5 && whole.contains(&format!(".{known}.")) {
            return true;
        }
        if own.len() < 5 {
            return false;
        }
        let wanted = skeleton(own);
        // the same letters written otherwise; the same name under another ending may well be another firm of that name
        if seen == wanted && name != own {
            return true;
        }
        // "te1egram-login": a known name with an addition, written with other letters
        if seen.len() > wanted.len() && seen.contains(&wanted) && !name.replace('-', "").contains(own) {
            return true;
        }
        own.len() >= 7 && name != own && name.is_ascii() && apart(name, own)
    })
}

/// One letter is missing, extra, another, or two have changed places.
fn apart(a: &str, b: &str) -> bool {
    let (a, b) = (a.as_bytes(), b.as_bytes());
    let head = a.iter().zip(b).take_while(|(x, y)| x == y).count();
    let (ra, rb) = (&a[head..], &b[head..]);
    match a.len() as i32 - b.len() as i32 {
        0 => ra.len() > 0 && (ra[1..] == rb[1..] || (ra.len() > 1 && ra[0] == rb[1] && ra[1] == rb[0] && ra[2..] == rb[2..])),
        1 => ra[1..] == *rb,
        -1 => *ra == rb[1..],
        _ => false,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn signs(a: &str) -> u32 {
        look(a).unwrap().signs
    }

    #[test]
    fn real_sites_are_quiet() {
        for a in [
            "https://telegram.org/faq", "https://web.telegram.org/k/", "https://accounts.google.com/x", "https://www.google.com.ua/", "https://github.com/a/b", "https://example.com/", "https://amazon.de/dp/1",
            "https://пример.рф/путь", "https://news.ycombinator.com/item?id=1", "https://monobank.ua", "https://telegraph.co.uk/", "https://wise.com",
        ] {
            assert_eq!(signs(a), 0, "{a}: {:?}", look(a));
        }
    }

    #[test]
    fn false_sites_are_seen() {
        for (a, sign) in [
            ("https://telegram.org@evil.com/", NAME_BEFORE),
            ("https://192.168.1.4/login", NUMBERS),
            ("https://tеlegram.org/", MIXED | LOOKALIKE),
            ("https://te1egram.org", LOOKALIKE),
            ("https://telegram.org.evil.com", LOOKALIKE),
            ("https://telegrarn.org", LOOKALIKE),
            ("https://telergam.org", LOOKALIKE),
            ("https://binnance.com", LOOKALIKE),
            ("https://site.com/files/a.APK?x=1", PROGRAM),
            ("https://bit.ly/abc", SHORT),
            ("http://example.com", OPEN),
        ] {
            assert_eq!(signs(a), sign, "{a}: {:?}", look(a));
        }
        assert_eq!(look("https://te1egram.org").unwrap().like, "telegram.org");
    }

    #[test]
    fn names_are_decoded() {
        assert_eq!(look("https://xn--e1afmkfd.xn--p1ai/").unwrap().host, "пример.рф");
        assert_eq!(look("https://XN--BCHER-KVA.example").unwrap().host, "bücher.example");
        assert_eq!(look("https://xn--$$$.com").unwrap().host, "xn--$$$.com");
        assert_eq!(look("https://a.b.co.uk").unwrap().domain, "b.co.uk");
    }

    #[test]
    fn marks_go_and_the_rest_stays() {
        let c = |a: &str| look(a).unwrap().clean;
        assert_eq!(c("https://a.com/p?utm_source=x&id=5&fbclid=1#top"), "https://a.com/p?id=5#top");
        assert_eq!(c("https://a.com/p?utm_source=x"), "https://a.com/p");
        assert_eq!(c("https://a.com/p?b=%20&&c"), "https://a.com/p?b=%20&&c");
        assert_eq!(c("https://www.youtube.com/watch?v=1&si=2&t=5"), "https://www.youtube.com/watch?v=1&t=5");
        assert_eq!(c("https://a.com/?si=2"), "https://a.com/?si=2");
    }

    #[test]
    fn nonsense_does_not_break() {
        for a in ["", "://", "https://", "https://@", "https://[::1", "mailto:a@b", "https://.", "https://xn--", "https://xn--a-", "https://xn--99999999999/"] {
            let _ = look(a);
        }
    }
}
