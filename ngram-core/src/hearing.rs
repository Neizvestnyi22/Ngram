//! What is heard in a video: speech, music or nothing. The recogniser of speech (tinyasr) takes whatever it is given from
//! the beginning; here the parts where somebody speaks are found and put together for it, and music is told from
//! speech, so that a clip without a word is not a clip about nothing. Sound is mono, 16 kHz.

use std::f32::consts::PI;

pub const RATE: usize = 16000;
const FRAME: usize = 512;
const HOP: usize = 256;
/// Frames in a second.
const FPS: f32 = RATE as f32 / HOP as f32;
const BANDS: usize = 24;
/// One verdict is about this many frames (two seconds) and comes every second.
const WINDOW: usize = 125;
const STEP: usize = 62;
const FEATURES: usize = 8;

/// The verdicts, one for every second.
pub struct Scene {
    pub speech: Vec<f32>,
    pub music: Vec<f32>,
    pub loud: Vec<bool>,
}

impl Scene {
    fn share(&self, of: &[f32], other: Option<&[f32]>) -> f32 {
        if of.is_empty() { return 0. }
        let count = (0..of.len()).filter(|&i| self.loud[i] && of[i] > 0.5 && other.is_none_or(|o| o[i] < 0.5)).count();
        count as f32 / of.len() as f32
    }

    /// The part of the time somebody speaks.
    pub fn speech_share(&self) -> f32 { self.share(&self.speech, None) }

    /// The part of the time there is music and nobody speaks over it.
    pub fn music_share(&self) -> f32 { self.share(&self.music, Some(&self.speech)) }

    /// Music from the beginning to the end, or nearly so, and no talk.
    pub fn is_music(&self) -> bool { self.music_share() >= 0.6 && self.speech_share() < 0.15 }
}

/// The transform of `FRAME` real values, as squared sizes of `FRAME / 2` waves.
struct Waves {
    window: Vec<f32>,
    turns: Vec<(f32, f32)>,
    re: Vec<f32>,
    im: Vec<f32>,
}

impl Waves {
    fn new() -> Self {
        Waves {
            window: (0..FRAME).map(|i| 0.5 - 0.5 * (2. * PI * i as f32 / FRAME as f32).cos()).collect(),
            turns: (0..FRAME / 2).map(|k| { let a = -2. * PI * k as f32 / FRAME as f32; (a.cos(), a.sin()) }).collect(),
            re: vec![0.; FRAME],
            im: vec![0.; FRAME],
        }
    }

    fn power(&mut self, frame: &[f32], out: &mut [f32]) {
        let bits = FRAME.trailing_zeros();
        for (i, v) in frame.iter().enumerate() {
            let to = i.reverse_bits() >> (usize::BITS - bits);
            self.re[to] = v * self.window[i];
            self.im[to] = 0.;
        }
        let mut half = 1;
        while half < FRAME {
            let step = FRAME / 2 / half;
            for start in (0..FRAME).step_by(2 * half) {
                for k in 0..half {
                    let (c, s) = self.turns[k * step];
                    let (a, b) = (start + k, start + k + half);
                    let (r, i) = (self.re[b] * c - self.im[b] * s, self.re[b] * s + self.im[b] * c);
                    self.re[b] = self.re[a] - r;
                    self.im[b] = self.im[a] - i;
                    self.re[a] += r;
                    self.im[a] += i;
                }
            }
            half *= 2;
        }
        for (k, slot) in out.iter_mut().enumerate() { *slot = self.re[k] * self.re[k] + self.im[k] * self.im[k] }
    }
}

/// What every frame is like: its strength in decibels, its bands, and how much of it are steady tones.
struct Frames {
    level: Vec<f32>,
    bands: Vec<[f32; BANDS]>,
    /// The part of the strength in narrow peaks that stay where they were a moment ago.
    steady: Vec<f32>,
    /// How much of the strength is in the narrow peaks at all.
    tones: Vec<f32>,
    low: Vec<f32>,
}

fn frames(pcm: &[f32]) -> Frames {
    // wind, engines and a hand on the microphone hum below the voice, often louder than it
    let mut clean: Vec<f32> = pcm.iter().map(|v| if v.is_finite() { v.clamp(-1., 1.) } else { 0. }).collect();
    without_rumble(&mut clean);
    let pcm = &clean[..];
    let count = if pcm.len() < FRAME { 0 } else { (pcm.len() - FRAME) / HOP + 1 };
    let mut out = Frames { level: Vec::with_capacity(count), bands: Vec::with_capacity(count), steady: Vec::with_capacity(count), tones: Vec::with_capacity(count), low: Vec::with_capacity(count) };
    let mel = |hz: f32| 2595. * (1. + hz / 700.).log10();
    let hz = |mel: f32| 700. * (10f32.powf(mel / 2595.) - 1.);
    let (from, to) = (mel(60.), mel(7600.));
    let edges: Vec<usize> = (0..=BANDS).map(|i| (hz(from + (to - from) * i as f32 / BANDS as f32) * FRAME as f32 / RATE as f32).round() as usize).collect();
    let mut waves = Waves::new();
    let mut power = vec![0f32; FRAME / 2];
    // the peaks of the last frames: a tone of an instrument stays in its place, the voice glides
    const BACK: usize = 6;
    let mut peaks: Vec<Vec<bool>> = vec![vec![false; FRAME / 2]; BACK];
    for i in 0..count {
        waves.power(&pcm[i * HOP..i * HOP + FRAME], &mut power);
        let total: f32 = power[2..].iter().sum::<f32>() + 1e-9;
        out.level.push(10. * total.log10());
        let mut bands = [0f32; BANDS];
        for (b, slot) in bands.iter_mut().enumerate() {
            let (a, z) = (edges[b].max(1), edges[b + 1].max(edges[b] + 1).min(FRAME / 2));
            *slot = 10. * (power[a..z].iter().sum::<f32>() / (z - a) as f32 + 1e-9).log10();
        }
        out.bands.push(bands);
        let mut now = vec![false; FRAME / 2];
        let (mut tones, mut steady) = (0., 0.);
        let old = &peaks[i % BACK];
        for k in 3..FRAME / 2 - 3 {
            let p = power[k];
            if p > power[k - 1] && p >= power[k + 1] && p > 4. * (power[k - 3] + power[k + 3]) * 0.5 && p > total * 1e-3 {
                now[k] = true;
                let part = power[k - 1] + p + power[k + 1];
                tones += part;
                if old[k] { steady += part }
            }
        }
        peaks[i % BACK] = now;
        out.tones.push(tones / total);
        out.steady.push(steady / total);
        out.low.push(power[1..7].iter().sum::<f32>() / total);
    }
    out
}

/// The numbers the verdict about one window is made of, each about from 0 to 1.
fn features(f: &Frames, from: usize, to: usize) -> [f32; FEATURES] {
    let n = (to - from) as f32;
    let level = &f.level[from..to];
    let mean = level.iter().sum::<f32>() / n;
    let strongest = level.iter().cloned().fold(f32::MIN, f32::max);
    // speech is full of small breaks
    let quiet = level.iter().filter(|&&v| v < strongest - 22.).count() as f32 / n;
    let sway = (level.iter().map(|v| (v - mean) * (v - mean)).sum::<f32>() / n).sqrt() / 15.;
    // syllables: from three to seven in a second
    let wave = |hz: f32| {
        let (mut c, mut s) = (0f32, 0f32);
        for (i, v) in level.iter().enumerate() {
            let a = 2. * PI * hz * i as f32 / FPS;
            let w = 0.5 - 0.5 * (2. * PI * i as f32 / n).cos();
            let v = (v - mean).max(-25.) * w;
            c += v * a.cos();
            s += v * a.sin();
        }
        c * c + s * s
    };
    let sum = |from: f32, to: f32| { let mut at = from; let mut all = 0.; while at < to { all += wave(at); at += 0.5 } all };
    let (slow, syllables, fast) = (sum(0.5, 2.5), sum(2.5, 7.5), sum(7.5, 14.));
    let rhythm = syllables / (slow + syllables + fast + 1e-6);
    // how much the sound changes its colour from one moment to the next
    let mut change = 0.;
    for i in from + 3..to {
        let (a, b) = (&f.bands[i], &f.bands[i - 3]);
        change += (0..BANDS).map(|k| (a[k] - b[k]).abs().min(30.)).sum::<f32>() / BANDS as f32;
    }
    let part = |all: &[f32]| {
        // the loud frames count: in the breaks there is only noise
        let (mut sum, mut count) = (0., 0f32);
        for i in 0..level.len() { if level[i] > strongest - 25. { sum += all[from + i]; count += 1. } }
        sum / count.max(1.)
    };
    // the voice has its strength in the middle
    let middle = {
        let (mut inside, mut all) = (0f32, 0f32);
        for i in from..to { for (k, b) in f.bands[i].iter().enumerate() { let p = 10f32.powf(b / 10.); all += p; if (4..19).contains(&k) { inside += p } } }
        inside / (all + 1e-9)
    };
    [quiet, sway.min(2.), rhythm, change / n / 10., part(&f.steady), part(&f.tones), part(&f.low), middle]
}

/// Found on recordings of speech, music, both together and noise; the last number is added as it is.
const SPEECH: [f32; FEATURES + 1] = [-0.84, 0.43, 1.86, 2.84, -8.66, 10.57, -2.22, -6.31, -3.77];
const MUSIC: [f32; FEATURES + 1] = [-3.52, -0.04, -1.42, 2.45, 9.93, -0.83, -2.72, 2.91, -3.21];

fn verdict(x: &[f32; FEATURES], weights: &[f32; FEATURES + 1]) -> f32 {
    let sum = x.iter().zip(weights).map(|(a, b)| a * b).sum::<f32>() + weights[FEATURES];
    1. / (1. + (-sum).exp())
}

/// For finding the weights.
pub fn measure(pcm: &[f32]) -> Vec<[f32; FEATURES]> {
    let f = frames(pcm);
    let count = f.level.len();
    let mut out = vec![];
    let mut at = 0;
    while at + WINDOW <= count {
        if f.level[at..at + WINDOW].iter().cloned().fold(f32::MIN, f32::max) > QUIET { out.push(features(&f, at, at + WINDOW)) }
        at += STEP;
    }
    out
}

/// Decibels of a frame below which there is nothing to hear.
const QUIET: f32 = -22.;

pub fn listen(pcm: &[f32]) -> Scene {
    let f = frames(pcm);
    let count = f.level.len();
    let mut out = Scene { speech: vec![], music: vec![], loud: vec![] };
    let mut at = 0;
    while at < count {
        let to = (at + WINDOW).min(count);
        let from = to.saturating_sub(WINDOW);
        if to - from < WINDOW / 2 { break }
        let loud = f.level[from..to].iter().cloned().fold(f32::MIN, f32::max) > QUIET;
        let x = features(&f, from, to);
        out.speech.push(if loud { verdict(&x, &SPEECH) } else { 0. });
        out.music.push(if loud { verdict(&x, &MUSIC) } else { 0. });
        out.loud.push(loud);
        at += STEP;
    }
    // one second between two others is most likely like them
    smooth(&mut out.speech);
    smooth(&mut out.music);
    out
}

fn smooth(values: &mut [f32]) {
    let old = values.to_vec();
    for i in 1..old.len().saturating_sub(1) { values[i] = (old[i - 1] + 2. * old[i] + old[i + 1]) / 4. }
}

/// What the recogniser of speech should be given of a long sound: the parts where somebody speaks, one after another,
/// not more than `most` samples. They are left as they are: it copes with noise better than with cleaned sound. A short
/// sound is given whole, and so is the beginning of one that is not clear; empty when there is surely nobody speaking.
pub fn voices(pcm: &[f32], scene: &Scene, most: usize) -> Vec<f32> {
    if scene.is_music() || !scene.loud.contains(&true) { return vec![] }
    if pcm.len() <= most { return pcm.to_vec() }
    let second = STEP * HOP;
    let mut parts: Vec<(usize, usize)> = vec![];
    for (i, &speech) in scene.speech.iter().enumerate() {
        if speech <= 0.5 || !scene.loud[i] { continue }
        // the verdict is about two seconds from here; the first and the last word must not be cut
        let (from, to) = ((i * second).saturating_sub(RATE), (i * second + WINDOW * HOP + RATE).min(pcm.len()));
        match parts.last_mut() {
            Some(last) if from <= last.1 + 2 * RATE => last.1 = to,
            _ => parts.push((from, to)),
        }
    }
    // a lonely second among the music is most likely a mistake; the longest talk comes first when there is no room for all
    if parts.iter().map(|p| p.1 - p.0).sum::<usize>() > most {
        parts.sort_by_key(|p| std::cmp::Reverse(p.1 - p.0));
        let mut room = most;
        parts.retain(|p| { let fits = room > 0; room = room.saturating_sub(p.1 - p.0); fits });
        parts.sort();
    }
    if parts.is_empty() { return pcm[..most].to_vec() }
    let mut out = vec![];
    for (from, to) in parts {
        if !out.is_empty() { out.extend(std::iter::repeat_n(0., RATE / 2)) }
        out.extend_from_slice(&pcm[from..to]);
    }
    out.truncate(most);
    out
}

fn without_rumble(part: &mut [f32]) {
    for _ in 0..3 { above(part, 90.) }
}

/// Leaves what is above `hz`.
fn above(part: &mut [f32], hz: f32) {
    let k = 1. / (1. + 2. * PI * hz / RATE as f32);
    let (mut before, mut last) = (part.first().copied().unwrap_or(0.), 0.);
    for v in part.iter_mut() {
        last = k * (last + *v - before);
        before = *v;
        *v = last;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn noise(count: usize, loud: f32) -> Vec<f32> {
        let mut x = 0x2545F4914F6CDD1Du64;
        (0..count).map(|_| { x ^= x << 13; x ^= x >> 7; x ^= x << 17; ((x >> 40) as f32 / 8388608. - 1.) * loud }).collect()
    }

    /// Chords of four voices, a new one every half a second, with a drum.
    fn tune(seconds: usize) -> Vec<f32> {
        let hiss = noise(seconds * RATE, 1.);
        (0..seconds * RATE).map(|i| {
            let (beat, t) = (i / (RATE / 2), i as f32 / RATE as f32);
            let root = 220. * 2f32.powf([0., 5., 7., 3.][beat / 4 % 4] / 12.);
            let hit = (-((i % (RATE / 2)) as f32) / 900.).exp();
            let tone: f32 = [0.5, 1., 1.26, 1.5, 2. + (beat % 3) as f32 * 0.5].iter().map(|k| { let p = 2. * PI * (root * k * t).fract(); p.sin() + 0.4 * (2. * p).sin() }).sum();
            0.05 * tone + 0.15 * hit * hiss[i]
        }).collect()
    }

    #[test]
    fn nothing_is_heard_in_silence_and_noise() {
        for sound in [vec![0.; 20 * RATE], noise(20 * RATE, 1e-4)] {
            let scene = listen(&sound);
            assert!(!scene.is_music() && scene.speech_share() == 0. && voices(&sound, &scene, 5 * RATE).is_empty());
        }
        let wind = noise(20 * RATE, 0.1);
        let scene = listen(&wind);
        assert!(!scene.is_music() && scene.speech_share() < 0.1);
        // not clear what it is: the recogniser may try
        assert_eq!(voices(&wind, &scene, 5 * RATE).len(), 5 * RATE);
    }

    #[test]
    fn music_is_music() {
        let sound = tune(20);
        let scene = listen(&sound);
        assert!(scene.is_music(), "{} {}", scene.music_share(), scene.speech_share());
        assert!(voices(&sound, &scene, 5 * RATE).is_empty());
    }

    #[test]
    fn any_length_and_any_values() {
        for count in [0, 1, FRAME - 1, FRAME, FRAME + HOP, WINDOW * HOP / 2, WINDOW * HOP, WINDOW * HOP + 7, 3 * RATE + 1] {
            let sound = noise(count, 0.2);
            let scene = listen(&sound);
            for most in [0, 1, count / 2, count, count + 5] { assert!(voices(&sound, &scene, most).len() <= most) }
        }
        let mut broken = noise(5 * RATE, 0.2);
        for (i, v) in [f32::NAN, f32::INFINITY, f32::NEG_INFINITY, 1e30].into_iter().enumerate() { broken[i * 9000 + 50] = v }
        let scene = listen(&broken);
        assert!(voices(&broken, &scene, 2 * RATE).len() <= 2 * RATE);
    }
}
