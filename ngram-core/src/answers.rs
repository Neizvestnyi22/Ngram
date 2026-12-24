//! "Already answered": finds earlier replies to a question that is being typed.

use crate::words::{lower, split, stem};
use std::collections::{HashMap, HashSet};

pub struct Message<'a> {
    pub text: &'a str,
    pub from: i64,
    /// Index of the message this one replies to, or -1.
    pub reply_to: i32,
}

const STOP: &[&str] = &[
    "и", "в", "во", "не", "что", "он", "на", "я", "с", "со", "как", "а", "то", "все", "она", "так", "его", "но", "да", "ты", "к", "у", "же", "вы", "за", "бы", "по", "только", "ее", "мне", "было", "вот", "от", "меня", "еще", "нет", "о", "из", "ему",
    "теперь", "когда", "даже", "ну", "ли", "если", "уже", "или", "ни", "быть", "был", "него", "до", "вас", "нибудь", "опять", "уж", "вам", "ведь", "там", "потом", "себя", "ничего", "ей", "может", "они", "тут", "где", "есть", "надо", "ней", "для", "мы",
    "тебя", "их", "чем", "была", "сам", "чтоб", "без", "будто", "чего", "раз", "тоже", "себе", "под", "будет", "ж", "тогда", "кто", "этот", "это", "эта", "эти", "какой", "какая", "какие", "какое", "почему", "зачем", "куда", "сколько", "можно", "кто-то",
    "подскажите", "подскажи", "скажите", "пожалуйста", "привет", "всем", "знает", "народ", "ребят", "ребята", "люди", "і", "й", "що", "як", "де", "коли", "чи", "це", "та", "є", "хто", "який", "яка", "які", "скільки", "чому", "будь", "ласка", "підкажіть",
    "the", "a", "an", "is", "are", "was", "were", "do", "does", "did", "to", "of", "in", "on", "at", "for", "and", "or", "it", "this", "that", "i", "you", "we", "they", "he", "she", "what", "when", "where", "who", "how", "why", "which", "can", "could", "would",
    "should", "will", "be", "been", "have", "has", "had", "with", "from", "please", "hi", "hello", "anyone", "know", "me", "my", "your", "our", "there", "any", "much", "many",
];
const ASKING: &[&str] = &[
    "как", "где", "когда", "кто", "что", "почему", "зачем", "куда", "сколько", "какой", "какая", "какие", "какое", "чем", "можно", "подскажите", "подскажи", "як", "де", "коли", "хто", "що", "чому", "скільки", "який", "яка", "які", "чи", "what", "when", "where", "who",
    "how", "why", "which", "can", "could", "does", "is", "are",
];

fn terms(text: &str) -> HashSet<String> {
    split(text).iter().map(|w| lower(&w.text)).filter(|w| w.chars().count() > 1 && !STOP.contains(&w.as_str())).map(|w| stem(&w)).collect()
}

pub fn is_question(text: &str) -> bool {
    let t = text.trim();
    t.ends_with('?') || t.contains("? ") || split(t).first().is_some_and(|w| ASKING.contains(&lower(&w.text).as_str())) && t.chars().count() < 200
}

/// Up to `limit` indices of messages (oldest first in, best first out) that look like an answer to `question`.
pub fn find(question: &str, messages: &[Message], limit: usize) -> Vec<usize> {
    let asked = terms(question);
    if asked.is_empty() || !is_question(question) {
        return Vec::new();
    }
    let docs: Vec<HashSet<String>> = messages.iter().map(|m| terms(m.text)).collect();
    let mut seen: HashMap<&str, usize> = HashMap::new();
    for d in &docs {
        for t in d {
            *seen.entry(t).or_default() += 1;
        }
    }
    let n = docs.len() as f64;
    let weight = |t: &String| (1.0 + n / (1.0 + *seen.get(t.as_str()).unwrap_or(&0) as f64)).ln();
    let total: f64 = asked.iter().map(weight).sum();
    // share of the question's meaning that a message covers
    let cover = |d: &HashSet<String>| asked.iter().filter(|t| d.contains(*t)).map(weight).sum::<f64>() / total;
    let need = if asked.len() == 1 { 0.99 } else { 0.6 };

    let mut score: HashMap<usize, f64> = HashMap::new();
    let mut add = |i: usize, s: f64| {
        let best = score.entry(i).or_insert(0.0);
        *best = best.max(s);
    };
    let useful = |i: usize| messages[i].text.chars().count() >= 2 && !is_question(messages[i].text);
    for i in 0..messages.len() {
        let c = cover(&docs[i]);
        if c < need {
            continue;
        }
        if !is_question(messages[i].text) {
            // a statement on the same subject that adds something of its own
            if docs[i].len() > asked.len() && asked.len() > 1 {
                add(i, c * 0.8);
            }
            continue;
        }
        let same: f64 = asked.intersection(&docs[i]).count() as f64 / asked.union(&docs[i]).count() as f64;
        let mut replied = false;
        for j in i + 1..messages.len() {
            if messages[j].reply_to == i as i32 && useful(j) {
                add(j, 1.0 + c + same);
                replied = true;
            }
        }
        if !replied {
            // no direct reply: the next words of somebody else, if they come at once
            if let Some(j) = (i + 1..messages.len().min(i + 4)).find(|&j| messages[j].from != messages[i].from) {
                if messages[j].reply_to < 0 && useful(j) {
                    add(j, 0.6 + (c + same) / 2.0);
                }
            }
        }
    }
    let mut best: Vec<(usize, f64)> = score.into_iter().collect();
    // newer answers first among equals
    best.sort_by(|a, b| b.1.total_cmp(&a.1).then(b.0.cmp(&a.0)));
    best.into_iter().take(limit).map(|x| x.0).collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn m(text: &str, from: i64, reply_to: i32) -> Message<'_> {
        Message { text, from, reply_to }
    }

    #[test]
    fn direct_reply() {
        let chat = [m("Во сколько завтра встреча?", 1, -1), m("я купил молоко", 2, -1), m("в 18:00 у входа", 3, 0), m("ок", 1, 2)];
        assert_eq!(find("когда завтра встреча?", &chat, 5), [2]);
    }

    #[test]
    fn next_message() {
        let chat = [m("какой пароль от вайфая?", 1, -1), m("ngram2026", 2, -1), m("всем привет", 3, -1)];
        assert_eq!(find("подскажите пароль от вайфая", &chat, 5), [1]);
    }

    #[test]
    fn statement() {
        let chat = [m("Код домофона 45к, второй подъезд", 1, -1), m("погода супер", 2, -1)];
        assert_eq!(find("какой код домофона?", &chat, 5), [0]);
    }

    #[test]
    fn nothing_to_say() {
        let chat = [m("Во сколько встреча?", 1, -1), m("не знаешь?", 2, 0)];
        assert!(find("где купить велосипед?", &chat, 5).is_empty());
        assert!(find("во сколько встреча?", &chat, 5).is_empty());
        assert!(find("встреча в шесть", &chat, 5).is_empty(), "not a question");
        assert!(find("что?", &chat, 5).is_empty() && find("", &[], 5).is_empty());
    }

    #[test]
    fn limit_and_order() {
        let chat = [m("где скачать Ngram?", 1, -1), m("на гитхабе", 2, 0), m("в релизах", 3, 0), m("где скачать Ngram?", 4, -1), m("в закрепе", 5, 3)];
        assert_eq!(find("где скачать ngram?", &chat, 2), [4, 2]);
    }
}
