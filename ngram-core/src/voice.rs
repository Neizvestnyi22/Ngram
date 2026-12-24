//! Voice effects for 16-bit mono sound. Works on a stream, so a long recording never sits in memory.

use std::f32::consts::PI;

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Effect {
    Chipmunk,
    Robot,
    Echo,
    Giant,
    WalkieTalkie,
    Cave,
}

impl Effect {
    pub fn from_id(id: i32) -> Option<Effect> {
        [Effect::Chipmunk, Effect::Robot, Effect::Echo, Effect::Giant, Effect::WalkieTalkie, Effect::Cave].get(usize::try_from(id - 1).ok()?).copied()
    }
}

pub struct Changer {
    chain: Vec<Box<dyn Stage + Send>>,
}

trait Stage {
    fn run(&mut self, input: Vec<f32>) -> Vec<f32>;
    /// What is still sounding after the end of the recording.
    fn tail(&mut self) -> Vec<f32> {
        Vec::new()
    }
}

impl Changer {
    pub fn new(effect: Effect, rate: u32) -> Changer {
        let r = rate as f32;
        let chain: Vec<Box<dyn Stage + Send>> = match effect {
            Effect::Chipmunk => vec![Box::new(Pitch::new(r, 1.6))],
            Effect::Giant => vec![Box::new(Pitch::new(r, 0.68)), Box::new(Filter::new(vec![Biquad::low_shelf(r, 180.0, 5.0)], 0.9))],
            Effect::Robot => vec![Box::new(Robot::new(r)), Box::new(Filter::new(vec![Biquad::high_pass(r, 90.0)], 1.0))],
            Effect::Echo => vec![Box::new(Echo::new(r, 0.27, 0.42))],
            Effect::WalkieTalkie => vec![Box::new(Radio::new(r))],
            Effect::Cave => vec![Box::new(Reverb::new(r))],
        };
        Changer { chain }
    }

    fn through(&mut self, from: usize, mut x: Vec<f32>) -> Vec<f32> {
        for s in &mut self.chain[from..] {
            x = s.run(x);
        }
        x
    }

    pub fn push(&mut self, input: &[i16]) -> Vec<i16> {
        let x = input.iter().map(|&s| s as f32 / 32768.0).collect();
        to_pcm(&self.through(0, x))
    }

    pub fn finish(&mut self) -> Vec<i16> {
        let mut out = Vec::new();
        for i in 0..self.chain.len() {
            let t = self.chain[i].tail();
            out.extend(to_pcm(&self.through(i + 1, t)));
        }
        out
    }
}

/// Straight up to 0.8, then bends smoothly, so loud sounds do not crackle.
fn soft(x: f32) -> f32 {
    let a = x.abs();
    if a <= 0.8 { x } else { x.signum() * (0.8 + 0.2 * ((a - 0.8) / 0.2).tanh()) }
}

fn to_pcm(x: &[f32]) -> Vec<i16> {
    x.iter().map(|&s| (soft(s) * 32767.0) as i16).collect()
}

/// Changes pitch and keeps the length: stretches by matching pieces of the wave (WSOLA), then resamples.
struct Pitch {
    factor: f32,
    hop: usize,
    seek: usize,
    window: Vec<f32>,
    input: Vec<f32>,
    /// Where the next piece should be taken from, in `input`.
    next: f64,
    expected: Vec<f32>,
    overlap: Vec<f32>,
    stretched: Vec<f32>,
    read: f64,
    taken: usize,
    given: usize,
}

impl Pitch {
    fn new(rate: f32, factor: f32) -> Pitch {
        let hop = (rate * 0.016) as usize;
        let seek = (rate * 0.008) as usize;
        let window = (0..2 * hop).map(|i| 0.5 - 0.5 * (PI * i as f32 / hop as f32).cos()).collect();
        // silence in front lets the first piece start from a full window
        Pitch { factor, hop, seek, window, input: vec![0.0; hop + seek], next: seek as f64, expected: Vec::new(), overlap: vec![0.0; hop], stretched: Vec::new(), read: hop as f64, taken: 0, given: 0 }
    }

    /// The offset near `centre` where the wave best continues what has already been written.
    fn align(&self, centre: usize) -> usize {
        if self.expected.is_empty() {
            return centre;
        }
        let from = centre - self.seek;
        let score = |start: usize, step: usize| {
            let (mut dot, mut energy) = (0.0f32, 1e-6f32);
            for (a, b) in self.expected.iter().step_by(step).zip(self.input[start..start + self.hop].iter().step_by(step)) {
                dot += a * b;
                energy += b * b;
            }
            dot / energy.sqrt()
        };
        let best = |range: &mut dyn Iterator<Item = usize>, step| range.map(|p| (p, score(p, step))).fold((centre, f32::MIN), |m, x| if x.1 > m.1 { x } else { m }).0;
        // rough look first, then an exact one around the winner
        let rough = best(&mut (from..=centre + self.seek).step_by(4), 4);
        best(&mut (rough.saturating_sub(4).max(from)..=(rough + 4).min(centre + self.seek)), 1)
    }

    fn stretch(&mut self) {
        let step = self.hop as f64 / self.factor as f64;
        while self.next as usize + self.seek + 3 * self.hop <= self.input.len() {
            let at = self.align(self.next as usize);
            for i in 0..self.hop {
                self.stretched.push(self.overlap[i] + self.input[at + i] * self.window[i]);
                self.overlap[i] = self.input[at + self.hop + i] * self.window[self.hop + i];
            }
            self.expected = self.input[at + self.hop..at + 2 * self.hop].to_vec();
            self.next += step;
        }
        let used = (self.next as usize).saturating_sub(self.seek).min(self.input.len());
        self.input.drain(..used);
        self.next -= used as f64;
    }

    fn resample(&mut self) -> Vec<f32> {
        let mut out = Vec::with_capacity((self.stretched.len() as f32 / self.factor) as usize + 1);
        while (self.read as usize) + 2 < self.stretched.len() {
            let i = self.read as usize;
            let f = self.read.fract() as f32;
            let p = |k: usize| self.stretched[k];
            // cubic interpolation keeps the high frequencies clean
            let (a, b, c, d) = (p(i.saturating_sub(1)), p(i), p(i + 1), p(i + 2));
            out.push(b + 0.5 * f * (c - a + f * (2.0 * a - 5.0 * b + 4.0 * c - d + f * (3.0 * (b - c) + d - a))));
            self.read += self.factor as f64;
        }
        let used = (self.read as usize).saturating_sub(1).min(self.stretched.len());
        self.stretched.drain(..used);
        self.read -= used as f64;
        out
    }
}

impl Stage for Pitch {
    fn run(&mut self, x: Vec<f32>) -> Vec<f32> {
        self.taken += x.len();
        self.input.extend(x);
        self.stretch();
        let out = self.resample();
        self.given += out.len();
        out
    }

    fn tail(&mut self) -> Vec<f32> {
        let missing = self.taken.saturating_sub(self.given);
        let taken = self.taken;
        let mut out = self.run(vec![0.0; 6 * self.hop + 2 * self.seek]);
        self.taken = taken;
        out.truncate(missing);
        out
    }
}

/// Second-order filter (RBJ formulas).
struct Biquad {
    b: [f32; 3],
    a: [f32; 2],
    z: [f32; 2],
}

impl Biquad {
    fn new(b: [f32; 3], a0: f32, a1: f32, a2: f32) -> Biquad {
        Biquad { b: b.map(|v| v / a0), a: [a1 / a0, a2 / a0], z: [0.0; 2] }
    }

    fn angle(rate: f32, freq: f32) -> (f32, f32) {
        let w = 2.0 * PI * freq.min(rate * 0.45) / rate;
        (w.cos(), w.sin() / (2.0 * 0.707))
    }

    fn high_pass(rate: f32, freq: f32) -> Biquad {
        let (c, k) = Self::angle(rate, freq);
        Self::new([(1.0 + c) / 2.0, -1.0 - c, (1.0 + c) / 2.0], 1.0 + k, -2.0 * c, 1.0 - k)
    }

    fn low_pass(rate: f32, freq: f32) -> Biquad {
        let (c, k) = Self::angle(rate, freq);
        Self::new([(1.0 - c) / 2.0, 1.0 - c, (1.0 - c) / 2.0], 1.0 + k, -2.0 * c, 1.0 - k)
    }

    fn low_shelf(rate: f32, freq: f32, db: f32) -> Biquad {
        let a = 10f32.powf(db / 40.0);
        let (c, k) = Self::angle(rate, freq);
        let s = 2.0 * a.sqrt() * k;
        Self::new([a * (a + 1.0 - (a - 1.0) * c + s), 2.0 * a * (a - 1.0 - (a + 1.0) * c), a * (a + 1.0 - (a - 1.0) * c - s)], a + 1.0 + (a - 1.0) * c + s, -2.0 * (a - 1.0 + (a + 1.0) * c), a + 1.0 + (a - 1.0) * c - s)
    }

    fn step(&mut self, x: f32) -> f32 {
        let y = self.b[0] * x + self.z[0];
        self.z[0] = self.b[1] * x - self.a[0] * y + self.z[1];
        self.z[1] = self.b[2] * x - self.a[1] * y;
        y
    }
}

struct Filter {
    filters: Vec<Biquad>,
    gain: f32,
}

impl Filter {
    fn new(filters: Vec<Biquad>, gain: f32) -> Filter {
        Filter { filters, gain }
    }
}

impl Stage for Filter {
    fn run(&mut self, mut x: Vec<f32>) -> Vec<f32> {
        for s in &mut x {
            *s = self.filters.iter_mut().fold(*s, |v, f| f.step(v)) * self.gain;
        }
        x
    }
}

/// In-place FFT; `re.len()` is a power of two. The inverse is scaled.
fn fft(re: &mut [f32], im: &mut [f32], inverse: bool) {
    let n = re.len();
    let mut j = 0;
    for i in 1..n {
        let mut bit = n >> 1;
        while j & bit != 0 {
            j ^= bit;
            bit >>= 1;
        }
        j |= bit;
        if i < j {
            re.swap(i, j);
            im.swap(i, j);
        }
    }
    let mut len = 2;
    while len <= n {
        let ang = if inverse { 2.0 } else { -2.0 } * PI / len as f32;
        let (wr, wi) = (ang.cos(), ang.sin());
        for start in (0..n).step_by(len) {
            let (mut cr, mut ci) = (1.0f32, 0.0f32);
            for k in start..start + len / 2 {
                let m = k + len / 2;
                let (tr, ti) = (re[m] * cr - im[m] * ci, re[m] * ci + im[m] * cr);
                (re[m], im[m]) = (re[k] - tr, im[k] - ti);
                re[k] += tr;
                im[k] += ti;
                (cr, ci) = (cr * wr - ci * wi, cr * wi + ci * wr);
            }
        }
        len *= 2;
    }
    if inverse {
        re.iter_mut().chain(im.iter_mut()).for_each(|v| *v /= n as f32);
    }
}

/// Drops the phase of every slice, which leaves the words but fixes the voice at one tone.
struct Robot {
    size: usize,
    hop: usize,
    window: Vec<f32>,
    input: Vec<f32>,
    out: Vec<f32>,
    taken: usize,
    given: usize,
}

impl Robot {
    fn new(rate: f32) -> Robot {
        let size = ((rate * 0.021) as usize).next_power_of_two();
        let window = (0..size).map(|i| 0.5 - 0.5 * (2.0 * PI * i as f32 / size as f32).cos()).collect();
        Robot { size, hop: (rate / 110.0) as usize, window, input: vec![0.0; size / 2], out: vec![0.0; size], taken: 0, given: 0 }
    }
}

impl Stage for Robot {
    fn run(&mut self, x: Vec<f32>) -> Vec<f32> {
        self.taken += x.len();
        self.input.extend(x);
        let mut done = Vec::new();
        let mut pos = 0;
        while pos + self.size <= self.input.len() {
            let mut re: Vec<f32> = self.input[pos..pos + self.size].iter().zip(&self.window).map(|(a, w)| a * w).collect();
            let mut im = vec![0.0; self.size];
            let loud = re.iter().map(|v| v * v).sum::<f32>();
            fft(&mut re, &mut im, false);
            for (r, i) in re.iter_mut().zip(im.iter_mut()) {
                (*r, *i) = (r.hypot(*i), 0.0);
            }
            fft(&mut re, &mut im, true);
            re.rotate_right(self.size / 2);
            // one pulse holds the energy of the slice; keep the loudness of the original
            let now = re.iter().zip(&self.window).map(|(v, w)| (v * w).powi(2)).sum::<f32>();
            let gain = (loud / now.max(1e-9)).sqrt().min(1.0) * 0.8;
            for ((o, v), w) in self.out.iter_mut().zip(&re).zip(&self.window) {
                *o += v * w * gain;
            }
            done.extend(self.out.drain(..self.hop));
            self.out.resize(self.size, 0.0);
            pos += self.hop;
        }
        self.input.drain(..pos);
        self.given += done.len();
        done
    }

    fn tail(&mut self) -> Vec<f32> {
        let missing = self.taken.saturating_sub(self.given);
        let mut out = self.run(vec![0.0; self.size * 2]);
        out.truncate(missing);
        out
    }
}

struct Echo {
    line: Vec<f32>,
    at: usize,
    feedback: f32,
    rate: f32,
}

impl Echo {
    fn new(rate: f32, seconds: f32, feedback: f32) -> Echo {
        Echo { line: vec![0.0; (rate * seconds) as usize], at: 0, feedback, rate }
    }
}

impl Stage for Echo {
    fn run(&mut self, mut x: Vec<f32>) -> Vec<f32> {
        for s in &mut x {
            let y = *s * 0.85 + self.line[self.at] * self.feedback;
            self.line[self.at] = y;
            self.at = (self.at + 1) % self.line.len();
            *s = y;
        }
        x
    }

    fn tail(&mut self) -> Vec<f32> {
        let mut out = self.run(vec![0.0; (self.rate * 1.1) as usize]);
        fade(&mut out);
        out
    }
}

fn fade(x: &mut [f32]) {
    let n = x.len() as f32;
    x.iter_mut().enumerate().for_each(|(i, s)| *s *= 1.0 - i as f32 / n);
}

/// Narrow band, overdrive, hiss under the voice, and the click with a short beep on release.
struct Radio {
    band: Vec<Biquad>,
    rate: f32,
    seed: u32,
    level: f32,
}

impl Radio {
    fn new(rate: f32) -> Radio {
        let band = vec![Biquad::high_pass(rate, 420.0), Biquad::high_pass(rate, 420.0), Biquad::low_pass(rate, 2900.0), Biquad::low_pass(rate, 2900.0)];
        Radio { band, rate, seed: 0x9E37_79B9, level: 0.0 }
    }

    fn noise(&mut self) -> f32 {
        self.seed ^= self.seed << 13;
        self.seed ^= self.seed >> 17;
        self.seed ^= self.seed << 5;
        self.seed as f32 / u32::MAX as f32 * 2.0 - 1.0
    }
}

impl Stage for Radio {
    fn run(&mut self, mut x: Vec<f32>) -> Vec<f32> {
        for s in &mut x {
            self.level += (s.abs() - self.level) * 0.002;
            let hiss = self.noise() * (0.012 + self.level * 0.10);
            let v = self.band.iter_mut().fold(*s * 1.5 + hiss, |v, f| f.step(v));
            *s = (v * 3.2).tanh() * 0.55;
        }
        x
    }

    fn tail(&mut self) -> Vec<f32> {
        let count = (self.rate * 0.24) as usize;
        let mut out = vec![0.0; count];
        for (i, s) in out.iter_mut().enumerate() {
            let t = i as f32 / self.rate;
            *s = if t < 0.05 {
                self.noise() * 0.16 * (1.0 - t / 0.05)
            } else if t < 0.18 {
                (2.0 * PI * 1450.0 * t).sin() * 0.2 * ((t - 0.05) / 0.01).min((0.18 - t) / 0.01).min(1.0)
            } else {
                0.0
            };
        }
        out
    }
}

/// Schroeder reverberation with damped combs (the layout known as Freeverb).
struct Reverb {
    combs: Vec<(Vec<f32>, usize, f32)>,
    passes: Vec<(Vec<f32>, usize)>,
    rate: f32,
}

impl Reverb {
    fn new(rate: f32) -> Reverb {
        let len = |samples: usize| (samples as f32 * rate / 44100.0 * 1.35) as usize;
        Reverb { combs: [1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617].map(|n| (vec![0.0; len(n)], 0, 0.0)).into(), passes: [556, 441, 341, 225].map(|n| (vec![0.0; len(n)], 0)).into(), rate }
    }
}

impl Stage for Reverb {
    fn run(&mut self, mut x: Vec<f32>) -> Vec<f32> {
        for s in &mut x {
            let mut wet = 0.0;
            for (line, at, low) in &mut self.combs {
                let y = line[*at];
                *low = y * 0.72 + *low * 0.28;
                line[*at] = *s * 0.03 + *low * 0.86;
                *at = (*at + 1) % line.len();
                wet += y;
            }
            for (line, at) in &mut self.passes {
                let y = line[*at];
                line[*at] = wet + y * 0.5;
                wet = y - wet;
                *at = (*at + 1) % line.len();
            }
            *s = *s * 0.62 + wet * 1.1;
        }
        x
    }

    fn tail(&mut self) -> Vec<f32> {
        let mut out = self.run(vec![0.0; (self.rate * 1.6) as usize]);
        fade(&mut out);
        out
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const RATE: u32 = 48000;

    fn tone(freq: f32, seconds: f32) -> Vec<i16> {
        (0..(RATE as f32 * seconds) as usize).map(|i| ((2.0 * PI * freq * i as f32 / RATE as f32).sin() * 12000.0) as i16).collect()
    }

    fn apply(e: Effect, x: &[i16], block: usize) -> Vec<i16> {
        let mut c = Changer::new(e, RATE);
        let mut out: Vec<i16> = x.chunks(block).flat_map(|b| c.push(b)).collect();
        out.extend(c.finish());
        out
    }

    /// Pitch by counting upward zero crossings in the steady middle.
    fn pitch(x: &[i16]) -> f32 {
        let m = &x[x.len() / 4..x.len() * 3 / 4];
        m.windows(2).filter(|w| w[0] < 0 && w[1] >= 0).count() as f32 / (m.len() as f32 / RATE as f32)
    }

    fn rms(x: &[i16]) -> f32 {
        (x.iter().map(|&s| (s as f32).powi(2)).sum::<f32>() / x.len() as f32).sqrt()
    }

    #[test]
    fn pitch_moves_and_length_stays() {
        let x = tone(200.0, 2.0);
        for (e, k) in [(Effect::Chipmunk, 1.6), (Effect::Giant, 0.68)] {
            let y = apply(e, &x, 1920);
            assert_eq!(y.len(), x.len(), "{e:?}");
            assert!((pitch(&y) / (200.0 * k) - 1.0).abs() < 0.03, "{e:?}: {}", pitch(&y));
            let loud = rms(&y[9600..y.len() - 9600]) / rms(&x);
            assert!((0.7..1.7).contains(&loud), "{e:?} loudness {loud}");
        }
    }

    #[test]
    fn robot_speaks_at_one_tone() {
        for f in [160.0, 250.0] {
            let y = apply(Effect::Robot, &tone(f, 1.0), 960);
            assert_eq!(y.len(), 48000);
            assert!(rms(&y) > 1500.0, "{}", rms(&y));
            // repeats every hop
            let hop = 48000 / 110;
            let (a, b) = (&y[20000..24000], &y[20000 + hop..24000 + hop]);
            let diff: f32 = a.iter().zip(b).map(|(p, q)| (*p as f32 - *q as f32).abs()).sum::<f32>() / 4000.0;
            assert!(diff < rms(&y) * 0.35, "{diff} of {}", rms(&y));
        }
    }

    #[test]
    fn tails_ring_and_die() {
        let x = tone(300.0, 0.5);
        for e in [Effect::Echo, Effect::Cave] {
            let y = apply(e, &x, 1000);
            assert!(y.len() > x.len() + 40000, "{e:?}");
            assert!(rms(&y[x.len()..x.len() + 9600]) > 300.0, "{e:?}");
            assert!(rms(&y[y.len() - 480..]) < 60.0, "{e:?}");
        }
        assert!(apply(Effect::WalkieTalkie, &x, 1000).len() > x.len());
    }

    #[test]
    fn block_size_does_not_matter() {
        let x: Vec<i16> = tone(180.0, 0.7).iter().zip(tone(410.0, 0.7)).map(|(a, b)| a / 2 + b / 2).collect();
        for id in 1..=6 {
            let e = Effect::from_id(id).unwrap();
            assert_eq!(apply(e, &x, 333), apply(e, &x, 4096), "{e:?}");
        }
    }

    #[test]
    fn odd_input() {
        assert!(Effect::from_id(0).is_none() && Effect::from_id(7).is_none() && Effect::from_id(-5).is_none());
        for id in 1..=6 {
            let e = Effect::from_id(id).unwrap();
            for n in [0, 1, 50] {
                apply(e, &vec![1000; n], 960);
            }
            let silence = apply(e, &vec![0; 48000], 960);
            assert!(rms(&silence[4000..40000]) < 400.0, "{e:?}");
            let loud = apply(e, &vec![i16::MAX; 9600], 960);
            assert!(!loud.is_empty());
            let mut c = Changer::new(e, 16000);
            c.push(&[5; 1600]);
            c.finish();
        }
    }
}
