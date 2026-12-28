//! Work on whole recordings: measuring, speed, tone, room, and the even loudness of the player. Everything goes through in pieces,
//! so a long track needs no more memory than a short one.

use std::f32::consts::PI;

/// What the first pass learns: how loud the recording is and where the sound starts and ends.
pub struct Meter {
    block: usize,
    channels: usize,
    sum: f32,
    peak: f32,
    count: usize,
    /// Mean square and peak of every 50 ms.
    blocks: Vec<(f32, f32)>,
}

const BLOCK_MS: usize = 50;
/// The loudness that recordings are brought to, as mean square: about -17 dB.
const WANTED: f32 = 0.02;
const QUIET: f32 = 1e-5;

impl Meter {
    pub fn new(rate: usize, channels: usize) -> Meter {
        Meter { block: (rate * BLOCK_MS / 1000).max(1), channels: channels.max(1), sum: 0.0, peak: 0.0, count: 0, blocks: Vec::new() }
    }

    pub fn push(&mut self, x: &[i16]) {
        for frame in x.chunks_exact(self.channels) {
            let v = frame.iter().map(|&s| s as f32 / 32768.0).sum::<f32>() / self.channels as f32;
            self.sum += v * v;
            self.peak = self.peak.max(v.abs());
            self.count += 1;
            if self.count == self.block {
                self.blocks.push((self.sum / self.count as f32, self.peak));
                (self.sum, self.peak, self.count) = (0.0, 0.0, 0);
            }
        }
    }

    /// The gain for an even loudness. Pauses do not count, or a talk with pauses would become too loud.
    pub fn gain(&self) -> f32 {
        let loud: Vec<f32> = self.blocks.iter().map(|b| b.0).filter(|&e| e > QUIET).collect();
        if loud.is_empty() {
            return 1.0;
        }
        let mean = loud.iter().sum::<f32>() / loud.len() as f32;
        let gate = mean * 0.1;
        let (sum, n) = loud.iter().filter(|&&e| e > gate).fold((0.0, 0), |(s, n), e| (s + e, n + 1));
        (WANTED / (sum / n.max(1) as f32)).sqrt().clamp(0.1, 8.0)
    }

    /// Where the sound starts and ends, in milliseconds, with a little air around.
    pub fn bounds(&self) -> (usize, usize) {
        let top = self.blocks.iter().map(|b| b.0).fold(0.0, f32::max);
        let gate = (top * 0.001).max(QUIET);
        let first = self.blocks.iter().position(|b| b.0 > gate).unwrap_or(0);
        let last = self.blocks.iter().rposition(|b| b.0 > gate).map_or(self.blocks.len(), |i| i + 1);
        (first.saturating_sub(2) * BLOCK_MS, (last + 3).min(self.blocks.len()) * BLOCK_MS)
    }

    /// `count` heights from 0 to 255 for drawing.
    pub fn wave(&self, count: usize) -> Vec<u8> {
        let top = self.blocks.iter().map(|b| b.1).fold(1e-4, f32::max);
        (0..count)
            .map(|i| {
                let from = i * self.blocks.len() / count.max(1);
                let to = ((i + 1) * self.blocks.len() / count.max(1)).max(from + 1).min(self.blocks.len());
                let peak = self.blocks.get(from..to).unwrap_or(&[]).iter().map(|b| b.1).fold(0.0, f32::max);
                (peak / top * 255.0) as u8
            })
            .collect()
    }
}

fn soft(x: f32) -> f32 {
    let a = x.abs();
    if a <= 0.85 { x } else { x.signum() * (0.85 + 0.15 * ((a - 0.85) / 0.15).tanh()) }
}

#[derive(Clone)]
struct Shelf {
    b: [f32; 3],
    a: [f32; 2],
    z: [f32; 2],
}

impl Shelf {
    fn new(rate: f32, freq: f32, db: f32, high: bool) -> Shelf {
        let g = 10f32.powf(db / 40.0);
        let w = 2.0 * PI * (freq / rate).min(0.49);
        let (sin, cos) = w.sin_cos();
        let k = 2.0 * g.sqrt() * sin / 2.0 * 2f32.sqrt();
        // the same formula for both, mirrored in frequency
        let s = if high { -1.0 } else { 1.0 };
        let a0 = (g + 1.0) + s * (g - 1.0) * cos + k;
        Shelf {
            b: [g * ((g + 1.0) - s * (g - 1.0) * cos + k) / a0, s * 2.0 * g * ((g - 1.0) - s * (g + 1.0) * cos) / a0, g * ((g + 1.0) - s * (g - 1.0) * cos - k) / a0],
            a: [-s * 2.0 * ((g - 1.0) + s * (g + 1.0) * cos) / a0, ((g + 1.0) + s * (g - 1.0) * cos - k) / a0],
            z: [0.0; 2],
        }
    }

    fn step(&mut self, x: f32) -> f32 {
        let y = self.b[0] * x + self.z[0];
        self.z[0] = self.b[1] * x - self.a[0] * y + self.z[1];
        self.z[1] = self.b[2] * x - self.a[1] * y;
        y
    }
}

/// Echoes of a room: four loops of different lengths and two smearing filters.
struct Room {
    loops: Vec<(Vec<f32>, usize, f32)>,
    smear: Vec<(Vec<f32>, usize)>,
}

impl Room {
    fn new(rate: f32, shift: usize) -> Room {
        let line = |ms: f32| vec![0.0; (rate * ms / 1000.0) as usize + shift];
        Room { loops: [29.7, 37.1, 41.1, 43.7].iter().map(|&ms| (line(ms), 0, 0.0)).collect(), smear: [5.0, 1.7].iter().map(|&ms| (line(ms), 0)).collect() }
    }

    fn step(&mut self, x: f32) -> f32 {
        let mut out = 0.0;
        for (line, at, damp) in &mut self.loops {
            let y = line[*at];
            *damp = y * 0.75 + *damp * 0.25;
            line[*at] = x + *damp * 0.84;
            *at = (*at + 1) % line.len();
            out += y * 0.25;
        }
        for (line, at) in &mut self.smear {
            let y = line[*at] - 0.7 * out;
            line[*at] = out + 0.7 * y;
            *at = (*at + 1) % line.len();
            out = y;
        }
        out
    }
}

/// Changes the length without the pitch: takes pieces of the wave where they fit best. All channels move together.
struct Stretch {
    factor: f64,
    channels: usize,
    hop: usize,
    seek: usize,
    window: Vec<f32>,
    input: Vec<f32>,
    next: f64,
    expected: Vec<f32>,
    overlap: Vec<f32>,
}

impl Stretch {
    fn new(rate: f32, channels: usize, factor: f64) -> Stretch {
        let hop = (rate * 0.02) as usize;
        let window = (0..2 * hop).map(|i| 0.5 - 0.5 * (PI * i as f32 / hop as f32).cos()).collect();
        let seek = (rate * 0.01) as usize;
        Stretch { factor, channels, hop, seek, window, input: vec![0.0; (hop + seek) * channels], next: seek as f64, expected: Vec::new(), overlap: vec![0.0; hop * channels] }
    }

    fn mono(&self, frame: usize) -> f32 {
        self.input[frame * self.channels..(frame + 1) * self.channels].iter().sum()
    }

    fn align(&self, centre: usize) -> usize {
        if self.expected.is_empty() {
            return centre;
        }
        let score = |start: usize, step: usize| {
            let (mut dot, mut energy) = (0.0f32, 1e-6f32);
            for i in (0..self.hop).step_by(step) {
                let b = self.mono(start + i);
                dot += self.expected[i] * b;
                energy += b * b;
            }
            dot / energy.sqrt()
        };
        let pick = |from: usize, to: usize, step: usize, thin: usize| {
            let mut best = (centre, f32::MIN);
            for p in (from..=to).step_by(step) {
                let s = score(p, thin);
                if s > best.1 {
                    best = (p, s);
                }
            }
            best.0
        };
        let (low, high) = (centre - self.seek, centre + self.seek);
        let rough = pick(low, high, 6, 6);
        pick(rough.saturating_sub(5).max(low), (rough + 5).min(high), 1, 3)
    }

    fn run(&mut self, x: &[f32], out: &mut Vec<f32>) {
        self.input.extend_from_slice(x);
        let c = self.channels;
        while (self.next as usize + self.seek + 3 * self.hop) * c <= self.input.len() {
            let at = self.align(self.next as usize);
            for i in 0..self.hop {
                for k in 0..c {
                    out.push(self.overlap[i * c + k] + self.input[(at + i) * c + k] * self.window[i]);
                    self.overlap[i * c + k] = self.input[(at + self.hop + i) * c + k] * self.window[self.hop + i];
                }
            }
            self.expected = (0..self.hop).map(|i| self.mono(at + self.hop + i)).collect();
            self.next += self.hop as f64 / self.factor;
        }
        let used = (self.next as usize).saturating_sub(self.seek).min(self.input.len() / c);
        self.input.drain(..used * c);
        self.next -= used as f64;
    }
}

pub struct Wishes {
    pub speed: f32,
    /// In half tones.
    pub pitch: f32,
    pub bass: f32,
    pub treble: f32,
    /// From 0 to 1.
    pub room: f32,
    pub around: bool,
    pub gain: f32,
}

pub struct Studio {
    from: usize,
    to: usize,
    /// Input frames for one output frame.
    ratio: f64,
    stretch: Option<Stretch>,
    waiting: Vec<f32>,
    read: f64,
    shelves: Vec<(Shelf, Shelf)>,
    toned: bool,
    rooms: Vec<Room>,
    room: f32,
    around: bool,
    angle: f32,
    turn: f32,
    gain: f32,
    rate: usize,
}

impl Studio {
    pub fn new(rate_from: usize, channels_from: usize, rate_to: usize, channels_to: usize, w: &Wishes) -> Studio {
        let (from, to) = (channels_from.max(1), channels_to.clamp(1, 2));
        let tone = 2f64.powf(w.pitch as f64 / 12.0);
        let speed = w.speed.clamp(0.25, 4.0) as f64;
        let stretch = tone / speed;
        let rate = rate_to as f32;
        Studio {
            from,
            to,
            ratio: tone * rate_from as f64 / rate_to as f64,
            stretch: if (stretch - 1.0).abs() > 0.002 { Some(Stretch::new(rate_from as f32, to, stretch)) } else { None },
            waiting: Vec::new(),
            read: 0.0,
            shelves: vec![(Shelf::new(rate, 150.0, w.bass, false), Shelf::new(rate, 5000.0, w.treble, true)); to],
            toned: w.bass != 0.0 || w.treble != 0.0,
            rooms: if w.room > 0.0 { (0..to).map(|i| Room::new(rate, i * 23)).collect() } else { Vec::new() },
            room: w.room.clamp(0.0, 1.0),
            around: w.around && to == 2,
            angle: 0.0,
            // one turn in eight seconds
            turn: 2.0 * PI / (8.0 * rate),
            gain: w.gain,
            rate: rate_to,
        }
    }

    pub fn push(&mut self, x: &[i16]) -> Vec<i16> {
        let mut mixed = Vec::with_capacity(x.len() / self.from * self.to);
        for frame in x.chunks_exact(self.from) {
            let left = frame[0] as f32 / 32768.0;
            let right = if self.from > 1 { frame[1] as f32 / 32768.0 } else { left };
            if self.to == 1 {
                mixed.push((left + right) * 0.5);
            } else {
                mixed.push(left);
                mixed.push(right);
            }
        }
        self.pass(&mixed)
    }

    fn pass(&mut self, x: &[f32]) -> Vec<i16> {
        match &mut self.stretch {
            Some(s) => s.run(x, &mut self.waiting),
            None => self.waiting.extend_from_slice(x),
        }
        let c = self.to;
        let frames = self.waiting.len() / c;
        let mut out = Vec::with_capacity((frames as f64 / self.ratio) as usize * c + c);
        while self.read as usize + 2 < frames {
            let i = self.read as usize;
            let f = self.read.fract() as f32;
            let mut one = [0.0f32; 2];
            for (k, v) in one.iter_mut().enumerate().take(c) {
                let p = |j: usize| self.waiting[j * c + k];
                let (a, b, d, e) = (p(i.saturating_sub(1)), p(i), p(i + 1), p(i + 2));
                *v = b + 0.5 * f * (d - a + f * (2.0 * a - 5.0 * b + 4.0 * d - e + f * (3.0 * (b - d) + e - a)));
            }
            self.colour(&mut one);
            out.extend(one.iter().take(c).map(|&v| (soft(v * self.gain) * 32767.0) as i16));
            self.read += self.ratio;
        }
        // one frame is kept for the curve through four points
        let used = (self.read as usize).saturating_sub(1).min(frames);
        self.waiting.drain(..used * c);
        self.read -= used as f64;
        out
    }

    fn colour(&mut self, one: &mut [f32; 2]) {
        for k in 0..self.to {
            if self.toned {
                let (low, high) = &mut self.shelves[k];
                one[k] = high.step(low.step(one[k]));
            }
            if let Some(room) = self.rooms.get_mut(k) {
                one[k] = one[k] * (1.0 - self.room * 0.4) + room.step(one[k]) * self.room * 0.9;
            }
        }
        if self.around {
            let middle = (one[0] + one[1]) * 0.5;
            let (sin, _) = self.angle.sin_cos();
            // what is behind comes a little from everywhere
            one[0] = (one[0] * 0.4 + middle * 0.6) * (1.0 - 0.8 * sin.max(0.0));
            one[1] = (one[1] * 0.4 + middle * 0.6) * (1.0 + 0.8 * sin.min(0.0));
            self.angle = (self.angle + self.turn) % (2.0 * PI);
        }
    }

    /// The rest of the sound and the last echoes.
    pub fn finish(&mut self) -> Vec<i16> {
        let air = match &self.stretch {
            Some(s) => 3 * s.hop + 2 * s.seek,
            None => 4,
        } + if self.rooms.is_empty() { 0 } else { (self.rate as f64 * self.ratio * 1.2) as usize };
        self.pass(&vec![0.0; air * self.to])
    }
}

/// Keeps the loudness of the player even: the gain moves slowly, only a sudden loud place turns it down at once.
pub struct Level {
    gain: f32,
    energy: f32,
    heard: f32,
}

impl Level {
    pub fn new() -> Level {
        Level { gain: 1.0, energy: 0.0, heard: 0.0 }
    }

    pub fn run(&mut self, x: &mut [i16], rate: usize, channels: usize) {
        let block = (rate / 50).max(1) * channels.max(1);
        for part in x.chunks_mut(block) {
            let seconds = part.len() as f32 / (rate * channels.max(1)) as f32;
            let now = part.iter().map(|&s| (s as f32 / 32768.0).powi(2)).sum::<f32>() / part.len().max(1) as f32;
            let before = self.gain;
            if now > QUIET {
                // the first seconds settle quickly, then the memory is ten seconds long
                self.heard = (self.heard + seconds).min(10.0);
                let share = (seconds / self.heard.max(0.4)).min(1.0);
                self.energy += (now - self.energy) * share;
                let wanted = (WANTED / self.energy.max(1e-6)).sqrt().clamp(0.25, 4.0);
                let pace = if wanted < self.gain { 0.6 } else { 2.5 };
                self.gain += (wanted - self.gain) * (seconds / pace).min(1.0);
            }
            let step = (self.gain - before) / part.len().max(1) as f32;
            for (i, s) in part.iter_mut().enumerate() {
                *s = (soft(*s as f32 / 32768.0 * (before + step * i as f32)) * 32767.0) as i16;
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const R: usize = 48000;

    fn tone(freq: f32, seconds: f32, loud: f32, channels: usize) -> Vec<i16> {
        (0..(R as f32 * seconds) as usize).flat_map(|i| vec![((i as f32 * freq * 2.0 * PI / R as f32).sin() * loud * 32767.0) as i16; channels]).collect()
    }

    fn plain() -> Wishes {
        Wishes { speed: 1.0, pitch: 0.0, bass: 0.0, treble: 0.0, room: 0.0, around: false, gain: 1.0 }
    }

    fn through(w: &Wishes, x: &[i16], from: usize, to: usize, rate: usize, block: usize) -> Vec<i16> {
        let mut s = Studio::new(R, from, rate, to, w);
        let mut out: Vec<i16> = x.chunks(block * from).flat_map(|b| s.push(b)).collect();
        out.extend(s.finish());
        out
    }

    fn crossings(x: &[i16], channels: usize) -> f32 {
        let m: Vec<i16> = x.iter().step_by(channels).copied().collect();
        let m = &m[m.len() / 4..m.len() * 3 / 4];
        m.windows(2).filter(|w| w[0] < 0 && w[1] >= 0).count() as f32 / (m.len() as f32 / R as f32)
    }

    fn rms(x: &[i16]) -> f32 {
        (x.iter().map(|&s| (s as f32 / 32768.0).powi(2)).sum::<f32>() / x.len() as f32).sqrt()
    }

    #[test]
    fn untouched_stays() {
        let x = tone(440.0, 1.0, 0.5, 2);
        let y = through(&plain(), &x, 2, 2, R, 1000);
        assert!((y.len() as i32 - x.len() as i32).abs() < 16);
        assert!(x.iter().zip(&y).skip(8).take(90000).all(|(a, b)| (a - b).abs() < 3));
    }

    #[test]
    fn speed_and_pitch_are_apart() {
        let x = tone(400.0, 3.0, 0.4, 2);
        let fast = through(&Wishes { speed: 1.5, ..plain() }, &x, 2, 2, R, 777);
        assert!((fast.len() as f32 / x.len() as f32 - 1.0 / 1.5).abs() < 0.03, "{}", fast.len() as f32 / x.len() as f32);
        assert!((crossings(&fast, 2) - 400.0).abs() < 8.0, "{}", crossings(&fast, 2));
        let high = through(&Wishes { pitch: 12.0, ..plain() }, &x, 2, 1, R, 777);
        assert!((high.len() as f32 / (x.len() / 2) as f32 - 1.0).abs() < 0.03);
        assert!((crossings(&high, 1) - 800.0).abs() < 16.0, "{}", crossings(&high, 1));
    }

    #[test]
    fn rate_changes() {
        let x = tone(300.0, 1.0, 0.4, 1);
        let y = through(&plain(), &x, 1, 1, 24000, 500);
        assert!((y.len() as i32 - 24000).abs() < 8);
    }

    #[test]
    fn tone_controls() {
        let (low, high) = (tone(60.0, 1.0, 0.1, 1), tone(12000.0, 1.0, 0.1, 1));
        let w = Wishes { bass: 12.0, ..plain() };
        assert!(rms(&through(&w, &low, 1, 1, R, 999)) > 3.0 * rms(&low));
        assert!((rms(&through(&w, &high, 1, 1, R, 999)) / rms(&high) - 1.0).abs() < 0.05);
        let w = Wishes { treble: 12.0, ..plain() };
        assert!(rms(&through(&w, &high, 1, 1, R, 999)) > 3.0 * rms(&high));
        assert!((rms(&through(&w, &low, 1, 1, R, 999)) / rms(&low) - 1.0).abs() < 0.05);
    }

    #[test]
    fn room_rings_and_dies() {
        let y = through(&Wishes { room: 1.0, ..plain() }, &tone(500.0, 0.5, 0.5, 2), 2, 2, R, 4096);
        let after = &y[(R as f32 * 1.04) as usize..(R as f32 * 1.2) as usize];
        assert!(rms(after) > 0.005, "{}", rms(after));
        assert!(rms(&y[y.len() - 2000..]) < rms(after));
        assert!(y.iter().all(|&s| s > i16::MIN));
    }

    #[test]
    fn around_moves() {
        let y = through(&Wishes { around: true, ..plain() }, &tone(500.0, 8.0, 0.5, 2), 2, 2, R, 4096);
        let side = |second: usize, k: usize| rms(&y[second * R * 2..(second + 1) * R * 2].iter().skip(k).step_by(2).copied().collect::<Vec<_>>());
        assert!(side(1, 1) > 2.0 * side(1, 0));
        assert!(side(5, 0) > 2.0 * side(5, 1));
    }

    #[test]
    fn meter_finds_sound() {
        let mut x = vec![0i16; R];
        x.extend(tone(300.0, 1.0, 0.05, 1));
        x.extend(vec![0i16; R]);
        let mut m = Meter::new(R, 1);
        x.chunks(1000).for_each(|b| m.push(b));
        let (a, b) = m.bounds();
        assert!((850..=1000).contains(&a) && (2000..=2200).contains(&b), "{a} {b}");
        let quiet = rms(&tone(300.0, 1.0, 0.05, 1));
        assert!((quiet * m.gain() - WANTED.sqrt()).abs() < 0.02);
        let wave = m.wave(30);
        assert!(wave[2] == 0 && wave[15] > 240 && wave[28] == 0);
    }

    #[test]
    fn silence_and_nothing() {
        let m = Meter::new(R, 2);
        assert_eq!(m.gain(), 1.0);
        assert_eq!(m.wave(4), vec![0; 4]);
        assert!(through(&Wishes { speed: 2.0, room: 1.0, ..plain() }, &[], 2, 2, R, 10).iter().all(|&s| s == 0));
    }

    #[test]
    fn player_is_even() {
        for loud in [0.03, 0.9] {
            let mut x = tone(300.0, 20.0, loud, 2);
            let mut level = Level::new();
            x.chunks_mut(3000).for_each(|b| level.run(b, R, 2));
            let end = rms(&x[x.len() - R..]);
            assert!(end > 0.07 && end < 0.2, "{loud} {end}");
        }
    }
}
