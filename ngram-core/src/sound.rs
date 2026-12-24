//! Sound as numbers: the wave of a voice message and what the player needs to follow the beat of a track.

use std::cell::RefCell;
use std::f64::consts::PI;

pub const WINDOW: usize = 2048;
const HALF: usize = WINDOW / 2;
const HOP: usize = 512;
const SILENCE: f32 = 1e-4;
const GAIN: f32 = 1000.0;

/// Everything that is the same for every window of a track.
struct Tables {
    hann: Vec<f32>,
    /// Cosines and sines of the passes, one pass after another.
    turns: Vec<(f32, f32)>,
    split: Vec<(f32, f32)>,
    re: Vec<f32>,
    im: Vec<f32>,
    re2: Vec<f32>,
    im2: Vec<f32>,
}

impl Tables {
    fn new() -> Self {
        let turn = |k: usize, n: usize| {
            let a = -2.0 * PI * k as f64 / n as f64;
            (a.cos() as f32, a.sin() as f32)
        };
        let mut turns = Vec::with_capacity(HALF);
        let mut l = HALF / 2;
        while l > 0 {
            turns.extend((0..l).map(|j| turn(j, 2 * l)));
            l /= 2;
        }
        Tables {
            hann: (0..WINDOW).map(|i| (0.5 - 0.5 * (2.0 * PI * i as f64 / (WINDOW - 1) as f64).cos()) as f32).collect(),
            turns,
            split: (0..HALF).map(|k| turn(k, WINDOW)).collect(),
            re: vec![0.0; HALF],
            im: vec![0.0; HALF],
            re2: vec![0.0; HALF],
            im2: vec![0.0; HALF],
        }
    }

    /// Stockham's transform of `re` and `im`: no reordering at the end.
    fn transform(&mut self) {
        let (mut l, mut m, mut at) = (HALF / 2, 1, 0);
        while l > 0 {
            let turns = &self.turns[at..at + l];
            let (ar, br) = self.re.split_at(HALF / 2);
            let (ai, bi) = self.im.split_at(HALF / 2);
            for (j, &(c, s)) in turns.iter().enumerate() {
                let from = j * m..(j + 1) * m;
                let (ar, br, ai, bi) = (&ar[from.clone()], &br[from.clone()], &ai[from.clone()], &bi[from]);
                let to = 2 * j * m..2 * (j + 1) * m;
                let (r0, r1) = self.re2[to.clone()].split_at_mut(m);
                let (i0, i1) = self.im2[to].split_at_mut(m);
                for k in 0..m {
                    r0[k] = ar[k] + br[k];
                    i0[k] = ai[k] + bi[k];
                    let (r, i) = (ar[k] - br[k], ai[k] - bi[k]);
                    r1[k] = r * c - i * s;
                    i1[k] = r * s + i * c;
                }
            }
            std::mem::swap(&mut self.re, &mut self.re2);
            std::mem::swap(&mut self.im, &mut self.im2);
            at += l;
            l /= 2;
            m *= 2;
        }
    }
}

thread_local!(static TABLES: RefCell<Tables> = RefCell::new(Tables::new()));

/// `ring` holds the last window of a track, its oldest sample at `start`. Fills the level of every band
/// (its bins go from `from` up to, not including, `to`) and returns the loudness of the newest part.
pub fn bands(ring: &[f32], start: usize, from: &[i32], to: &[i32], levels: &mut [f32]) -> Option<f32> {
    if ring.len() != WINDOW || start >= WINDOW || from.len() != levels.len() || to.len() != levels.len() {
        return None;
    }
    if from.iter().zip(to).any(|(&a, &b)| a < 0 || b <= a || b as usize > HALF) {
        return None;
    }
    TABLES.with(|t| {
        let t = &mut *t.borrow_mut();
        let sample = |i: usize| ring[(start + i) & (WINDOW - 1)];
        let sum: f64 = (WINDOW - HOP..WINDOW).map(|i| (sample(i) * sample(i)) as f64).sum();
        let rms = (sum / HOP as f64).sqrt() as f32;
        if rms < SILENCE {
            levels.fill(0.0);
            return Some(rms);
        }
        // the sound has no imaginary part, so two halves of it go through one transform
        for i in 0..HALF {
            t.re[i] = sample(2 * i) * t.hann[2 * i];
            t.im[i] = sample(2 * i + 1) * t.hann[2 * i + 1];
        }
        t.transform();
        for (level, (&a, &b)) in levels.iter_mut().zip(from.iter().zip(to)) {
            let mut sum = 0f32;
            for k in a as usize..b as usize {
                let j = (HALF - k) & (HALF - 1);
                let (er, ei) = ((t.re[k] + t.re[j]) * 0.5, (t.im[k] - t.im[j]) * 0.5);
                let (or, oi) = ((t.im[k] + t.im[j]) * 0.5, (t.re[j] - t.re[k]) * 0.5);
                let (c, s) = t.split[k];
                let (r, i) = (er + or * c - oi * s, ei + or * s + oi * c);
                sum += (r * r + i * i).sqrt();
            }
            *level = ((GAIN * sum * (4.0 / WINDOW as f32) / (b - a) as f32) as f64).ln_1p() as f32;
        }
        Some(rms)
    })
}

/// How much the values resemble themselves moved by 0, 1, 2… places.
pub fn autocorrelation(values: &[f32], out: &mut [f32]) -> bool {
    let n = values.len();
    if out.len() >= n {
        return false;
    }
    for (lag, slot) in out.iter_mut().enumerate() {
        let (a, b) = (&values[lag..], &values[..n - lag]);
        let mut lanes = [0f32; 8];
        let (mut x, mut y) = (a.chunks_exact(8), b.chunks_exact(8));
        for (p, q) in (&mut x).zip(&mut y) {
            for i in 0..8 {
                lanes[i] += p[i] * q[i];
            }
        }
        let rest: f64 = x.remainder().iter().zip(y.remainder()).map(|(p, q)| (p * q) as f64).sum();
        *slot = ((lanes.iter().map(|&v| v as f64).sum::<f64>() + rest) / (n - lag) as f64) as f32;
    }
    true
}

/// A hundred bars of five bits each, as voice messages carry them.
pub fn waveform(samples: &[i16]) -> [u8; 63] {
    const BARS: usize = 100;
    let step = (samples.len() / BARS).max(1);
    let loudest = |part: &[i16]| part.iter().map(|s| s.unsigned_abs()).max().unwrap_or(0);
    let mut bars = [0u16; BARS];
    // a bar is closed by the first sample after its part: the very first bar has one sample
    if let Some(first) = samples.first() {
        bars[0] = first.unsigned_abs();
        for (bar, part) in bars[1..].iter_mut().zip(samples[1..].chunks_exact(step)) {
            *bar = loudest(part);
        }
    }
    let sum: i64 = bars.iter().map(|&b| b as i64).sum();
    let peak = ((sum as f32 * 1.8 / BARS as f32) as i32 as u16).max(2500);
    let mut out = [0u8; 63];
    for (i, &bar) in bars.iter().enumerate() {
        let value = (bar.min(peak) as u32 * 31 / peak as u32).min(31) << (i * 5 % 8);
        out[i * 5 / 8] |= value as u8;
        if let Some(next) = out.get_mut(i * 5 / 8 + 1) {
            *next |= (value >> 8) as u8;
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn noise(seed: u64) -> impl FnMut() -> f32 {
        let mut s = seed;
        move || {
            s = s.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
            (s >> 40) as f32 / (1u64 << 23) as f32 - 1.0
        }
    }

    #[test]
    fn bands_match_the_definition() {
        let mut next = noise(5);
        let ring: Vec<f32> = (0..WINDOW).map(|_| next()).collect();
        let start = 700;
        let (from, to) = ([1, 40, 500, 1000], [40, 41, 512, 1024]);
        let mut levels = [0f32; 4];
        let rms = bands(&ring, start, &from, &to, &mut levels).unwrap();
        let x: Vec<f64> = (0..WINDOW)
            .map(|i| ring[(start + i) % WINDOW] as f64 * (0.5 - 0.5 * (2.0 * PI * i as f64 / 2047.0).cos()))
            .collect();
        for b in 0..4 {
            let sum: f64 = (from[b]..to[b])
                .map(|k| {
                    let (mut r, mut i) = (0f64, 0f64);
                    for (n, v) in x.iter().enumerate() {
                        let a = -2.0 * PI * (k as usize * n % WINDOW) as f64 / WINDOW as f64;
                        r += v * a.cos();
                        i += v * a.sin();
                    }
                    r.hypot(i)
                })
                .sum();
            let level = (1000.0 * sum * 4.0 / 2048.0 / (to[b] - from[b]) as f64).ln_1p();
            assert!((level - levels[b] as f64).abs() < 1e-4, "{b}: {level} {}", levels[b]);
        }
        assert!((rms - 0.577).abs() < 0.04);
    }

    #[test]
    fn silence_and_bad_input() {
        let mut levels = [1f32; 1];
        assert_eq!(bands(&[0.0; WINDOW], 0, &[1], &[5], &mut levels), Some(0.0));
        assert_eq!(levels, [0.0]);
        assert_eq!(bands(&[0.0; 10], 0, &[1], &[5], &mut levels), None);
        assert_eq!(bands(&[0.0; WINDOW], 0, &[1], &[5000], &mut levels), None);
        assert_eq!(waveform(&[]), [0; 63]);
        assert!(!autocorrelation(&[1.0], &mut [0.0; 3]));
    }

    #[test]
    fn a_period_is_found() {
        let values: Vec<f32> = (0..500).map(|i| if i % 50 == 0 { 1.0 } else { 0.0 }).collect();
        let mut out = vec![0f32; 200];
        assert!(autocorrelation(&values, &mut out));
        let best = (10..90).max_by(|&a, &b| out[a].total_cmp(&out[b])).unwrap();
        assert_eq!(best, 50);
    }

    /// The loop of the C code, word for word.
    fn old_waveform(samples: &[i16]) -> [u8; 63] {
        let rate = (samples.len() as i32 / 100).max(1) as u64;
        let (mut bars, mut peak, mut index) = ([0u16; 100], 0u16, 0);
        for (at, &s) in samples.iter().enumerate() {
            peak = peak.max((s as i32).unsigned_abs() as u16);
            if at as u64 % rate == 0 {
                if index < 100 {
                    bars[index] = peak;
                    index += 1;
                }
                peak = 0;
            }
        }
        let sum: i64 = bars.iter().map(|&b| b as i64).sum();
        let peak = ((sum as f32 * 1.8f32 / 100f32) as i32 as u16).max(2500);
        let mut bytes = [0u8; 67];
        for i in 0..100 {
            let value = (bars[i].min(peak) as i32 * 31 / peak as i32).min(31) & 31;
            let bits = (value << (i * 5 % 8)) as u16;
            bytes[i * 5 / 8] |= bits as u8;
            bytes[i * 5 / 8 + 1] |= (bits >> 8) as u8;
        }
        bytes[..63].try_into().unwrap()
    }

    #[test]
    fn the_wave_is_the_same_as_before() {
        let mut next = noise(9);
        for n in [1usize, 2, 50, 99, 100, 101, 199, 200, 1024, 4800, 48000, 160123] {
            for loud in [300.0, 9000.0, 32768.0] {
                let samples: Vec<i16> = (0..n).map(|i| (next() * loud * (i as f32 / 900.0).sin()) as i16).collect();
                assert_eq!(waveform(&samples), old_waveform(&samples), "{n} {loud}");
            }
        }
        assert_eq!(waveform(&[i16::MIN; 500]), old_waveform(&[i16::MIN; 500]));
    }
}
