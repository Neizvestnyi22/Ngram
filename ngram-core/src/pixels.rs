//! Small operations on bitmaps. Every one gives, byte for byte, the picture of the C++ code of Telegram it stands in for;
//! `drawDitheredGradient` differs only in its random noise.

use std::sync::OnceLock;

/// The formats of `android.graphics.Bitmap` that the native side can lock.
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Format {
    Rgba8888,
    Rgb565,
    Rgba4444,
    Alpha8,
    Half,
    Rgba1010102,
}

impl Format {
    pub fn from_id(id: i32) -> Option<Self> {
        Some(match id {
            1 => Format::Rgba8888,
            4 => Format::Rgb565,
            7 => Format::Rgba4444,
            8 => Format::Alpha8,
            9 => Format::Half,
            10 => Format::Rgba1010102,
            _ => return None,
        })
    }

    pub fn size(self) -> usize {
        match self {
            Format::Alpha8 => 1,
            Format::Rgb565 | Format::Rgba4444 => 2,
            Format::Rgba8888 | Format::Rgba1010102 => 4,
            Format::Half => 8,
        }
    }
}

pub struct Source<'a> {
    pub pixels: &'a [u8],
    pub width: usize,
    pub stride: usize,
    pub format: Format,
}

impl Source<'_> {
    fn lines(&self) -> impl Iterator<Item = &[u8]> {
        let line = self.width * self.format.size();
        self.pixels.chunks(self.stride).map(move |l| &l[..line])
    }
}

pub struct Layer<'a> {
    pub pixels: &'a mut [u8],
    pub width: usize,
    pub height: usize,
    pub stride: usize,
    pub format: Format,
}

impl Layer<'_> {
    fn lines(&mut self) -> impl Iterator<Item = &mut [u8]> {
        let line = self.width * self.format.size();
        self.pixels.chunks_mut(self.stride).map(move |l| &mut l[..line])
    }
}

const RGBA: Format = Format::Rgba8888;

pub fn copy(from: &Source, to: &mut Layer) -> Option<()> {
    if from.format != to.format {
        return None;
    }
    if from.stride == to.stride && from.stride == from.width * from.format.size() {
        to.pixels.copy_from_slice(from.pixels);
    } else {
        to.lines().zip(from.lines()).for_each(|(to, from)| to.copy_from_slice(from));
    }
    Some(())
}

pub fn extract_alpha(from: &Source, to: &mut Layer) -> Option<()> {
    if from.format != RGBA || to.format != Format::Alpha8 {
        return None;
    }
    for (to, from) in to.lines().zip(from.lines()) {
        for (to, p) in to.iter_mut().zip(from.chunks_exact(4)) {
            *to = (u32::from_le_bytes([p[0], p[1], p[2], p[3]]) >> 24) as u8;
        }
    }
    Some(())
}

/// Black, as opaque as the source is transparent; `intensity` weakens the source.
pub fn alpha_invert(from: &Source, to: &mut Layer, intensity: i32) -> Option<()> {
    let table: [u8; 256] = std::array::from_fn(|a| (255 - a as i64 * intensity as i64 / 255).clamp(0, 255) as u8);
    let (step, at) = match from.format {
        Format::Rgba8888 => (4, 3),
        Format::Alpha8 => (1, 0),
        _ => return None,
    };
    if to.format == Format::Alpha8 {
        for (to, from) in to.lines().zip(from.lines()) {
            to.iter_mut().zip(from.chunks_exact(step)).for_each(|(to, p)| *to = table[p[at] as usize]);
        }
    } else if to.format == RGBA {
        let table = table.map(|v| [0, 0, 0, v]);
        for (to, from) in to.lines().zip(from.lines()) {
            to.chunks_exact_mut(4).zip(from.chunks_exact(step)).for_each(|(to, p)| to.copy_from_slice(&table[p[at] as usize]));
        }
    } else {
        return None;
    }
    Some(())
}

/// Every channel through its own table, the result is opaque.
fn through(from: &Source, to: &mut Layer, [red, green, blue]: [&[u8; 256]; 3]) -> Option<()> {
    if from.format != RGBA || to.format != RGBA {
        return None;
    }
    for (to, from) in to.lines().zip(from.lines()) {
        for (to, p) in to.chunks_exact_mut(4).zip(from.chunks_exact(4)) {
            to.copy_from_slice(&[red[p[0] as usize], green[p[1] as usize], blue[p[2] as usize], 0xff]);
        }
    }
    Some(())
}

pub fn multiply(from: &Source, to: &mut Layer, factor: f32) -> Option<()> {
    if factor.is_nan() {
        return None;
    }
    let factor = factor.clamp(0.0, 1.0);
    let table = std::array::from_fn(|i| (i as f32 * factor + 0.5).min(255.0) as u8);
    through(from, to, [&table; 3])
}

/// The soft-light mix of an opaque background with one channel of an opaque colour, as Skia counts it.
fn soft_light_channel(color: u8, back: u8) -> u8 {
    let (cs, cb) = (color as f32 / 255.0, back as f32 / 255.0);
    let result = if cs <= 0.5 {
        cb * (1.0 + (2.0 * cs - 1.0) * (1.0 - cb))
    } else {
        let g = if cb <= 0.25 { (16.0 * cb * cb + 4.0 * cb) * (cb - 1.0) + 7.0 * cb } else { cb.sqrt() - cb };
        cb + (2.0 * cs - 1.0) * g
    };
    (result.clamp(0.0, 1.0) * 255.0 + 0.5) as u8
}

pub fn soft_light(from: &Source, to: &mut Layer, argb: u32) -> Option<()> {
    let [blue, green, red, alpha] = argb.to_le_bytes();
    if alpha == 0 {
        return if from.format == RGBA { copy(from, to) } else { None };
    }
    let part = |v: u8, of: u8| (v as u32 * of as u32 / 255) as u8;
    let table = |color| -> [u8; 256] {
        std::array::from_fn(|back| {
            let back = back as u8;
            part(soft_light_channel(color, back), alpha) + part(back, 255 - alpha)
        })
    };
    through(from, to, [&table(red), &table(green), &table(blue)])
}

/// ARGB mean of a piece of the picture, zero when the piece does not fit.
pub fn average(layer: &Layer, left: i32, top: i32, right: i32, bottom: i32) -> u32 {
    let fits = layer.format == RGBA && left >= 0 && top >= 0 && right > left && bottom > top && right as usize <= layer.width && bottom as usize <= layer.height;
    if !fits {
        return 0;
    }
    let (left, top, right, bottom) = (left as usize, top as usize, right as usize, bottom as usize);
    let mut sum = [0u64; 4];
    for y in top..bottom {
        let line = &layer.pixels[y * layer.stride + left * 4..y * layer.stride + right * 4];
        // the sums of a short piece fit 32 bits, which the processor adds several at a time
        for piece in line.chunks(4 << 16) {
            let mut part = [0u32; 4];
            for p in piece.chunks_exact(4) {
                (0..4).for_each(|c| part[c] += p[c] as u32);
            }
            (0..4).for_each(|c| sum[c] += part[c] as u64);
        }
    }
    let count = ((right - left) * (bottom - top)) as u64;
    let [r, g, b, a] = sum.map(|s| (s / count) as u32);
    a << 24 | r << 16 | g << 8 | b
}

/// Is it a dark picture with transparency, one that has to be inverted on a dark background?
pub fn needs_invert(layer: &Layer) -> bool {
    let size = layer.width * layer.height;
    if layer.stride != layer.width * 4 || layer.format.size() != 4 || size > 150 * 150 {
        return false;
    }
    let (mut transparent, mut matching, mut total) = (false, 0u32, 0u32);
    for p in layer.pixels.chunks_exact(4) {
        let alpha = p[3] as f32 / 255.0;
        let [r, g, b] = [p[0], p[1], p[2]].map(|c| (c as f32 * alpha) as u8);
        let (most, least) = (r.max(g).max(b), r.min(g).min(b));
        let saturation = if most == 0 { 0.0 } else { (most - least) as f32 / most as f32 };
        transparent |= p[3] < 255;
        if p[3] > 0 {
            total += 1;
            matching += (saturation < 0.1 && most as f32 / 255.0 < 0.25) as u32;
        }
    }
    transparent && total > 0 && (matching as f32 / total as f32) as f64 > 0.85
}

const LANES: u64 = 0x00ff_00ff_00ff_00ff;

/// The small blur of previews: four channels are counted at once inside one 64-bit number.
///
/// Radii above three always divide by 64, so 7 is exact and the others change the brightness: Telegram relies on it.
pub fn quick_blur(layer: &mut Layer, radius: i32) {
    let shift = match radius {
        1 => 2,
        3 => 4,
        4..=15 => 6,
        _ => return,
    };
    let (width, height, reach) = (layer.width, layer.height, radius as usize + 1);
    let span = radius as usize * 2 + 1;
    if span >= width || span >= height || width * height > 150 * 150 {
        return;
    }
    // the original looks at the line length and not at the format
    if layer.stride == width * 2 {
        blur_lanes(layer, reach, shift, 2, unpack565, pack565);
    } else if layer.stride == width * 4 {
        blur_lanes(layer, reach, shift, 4, unpack8888, pack8888);
    }
}

#[inline(always)]
fn unpack8888(p: &[u8]) -> u64 {
    p[0] as u64 | (p[1] as u64) << 16 | (p[2] as u64) << 32 | (p[3] as u64) << 48
}

#[inline(always)]
fn pack8888(v: u64, p: &mut [u8]) {
    p.copy_from_slice(&[v as u8, (v >> 16) as u8, (v >> 32) as u8, (v >> 48) as u8]);
}

#[inline(always)]
fn unpack565(p: &[u8]) -> u64 {
    let v = u16::from_le_bytes([p[0], p[1]]) as u64;
    (v >> 11) * 255 / 31 | ((v >> 5 & 0x3f) * 255 / 63) << 16 | ((v & 0x1f) * 255 / 31) << 32
}

#[inline(always)]
fn pack565(v: u64, p: &mut [u8]) {
    p.copy_from_slice(&[(v >> 13) as u8 & 0xe0 | (v >> 35) as u8 & 0x1f, v as u8 & 0xf8 | (v >> 21) as u8 & 7]);
}

#[inline(always)]
fn blur_lanes(layer: &mut Layer, reach: usize, shift: u32, size: usize, unpack: impl Fn(&[u8]) -> u64, pack: impl Fn(u64, &mut [u8])) {
    let (width, height, stride) = (layer.width, layer.height, layer.stride);
    let start = (reach * (reach + 1) / 2) as u64;
    let minus = (reach as u64 - 1).wrapping_neg();
    let mut middle = vec![0u64; width * height];
    let mut line = vec![0u64; width];
    for (out, pixels) in middle.chunks_exact_mut(width).zip(layer.pixels.chunks(stride)) {
        line.iter_mut().zip(pixels.chunks_exact(size)).for_each(|(v, p)| *v = unpack(p));
        let first = line[0];
        let (mut ball, mut sum) = (minus.wrapping_mul(first), first.wrapping_mul(start));
        for i in 1..reach {
            sum = sum.wrapping_add(line[i].wrapping_mul((reach - i) as u64));
            ball = ball.wrapping_add(line[i]);
        }
        for (x, out) in out.iter_mut().enumerate() {
            *out = sum >> shift & LANES;
            let (old, new) = (line[x.saturating_sub(reach)], line[(x + reach).min(width - 1)]);
            ball = ball.wrapping_add(old).wrapping_sub(line[x] << 1).wrapping_add(new);
            sum = sum.wrapping_add(ball);
        }
    }

    // all columns side by side: the memory goes in order and several columns fit one instruction
    let row = |y: usize| &middle[y * width..(y + 1) * width];
    let mut ball: Vec<u64> = row(0).iter().map(|v| minus.wrapping_mul(*v)).collect();
    let mut sum: Vec<u64> = row(0).iter().map(|v| v.wrapping_mul(start)).collect();
    for i in 1..reach {
        for ((sum, ball), v) in sum.iter_mut().zip(&mut ball).zip(row(i)) {
            *sum = sum.wrapping_add(v.wrapping_mul((reach - i) as u64));
            *ball = ball.wrapping_add(*v);
        }
    }
    for (y, pixels) in layer.pixels.chunks_mut(stride).enumerate() {
        pixels.chunks_exact_mut(size).zip(&sum).for_each(|(p, sum)| pack(sum >> shift, p));
        let (old, now, new) = (row(y.saturating_sub(reach)), row(y), row((y + reach).min(height - 1)));
        for (((sum, ball), (old, now)), new) in sum.iter_mut().zip(&mut ball).zip(old.iter().zip(now)).zip(new) {
            *ball = ball.wrapping_add(*old).wrapping_sub(now << 1).wrapping_add(*new);
            *sum = sum.wrapping_add(*ball);
        }
    }
}

/// Linear gradient with noise and the error diffusion of the original (its lower neighbours are found through the height,
/// not the line length; the picture is kept as it was).
pub fn dithered_gradient(layer: &mut Layer, colors: [u32; 2], from: (i32, i32), to: (i32, i32), seed: u32) -> Option<()> {
    if layer.format != RGBA {
        return None;
    }
    let (vx, vy) = (to.0.wrapping_sub(from.0), to.1.wrapping_sub(from.1));
    let magnitude = vx.wrapping_mul(vx).wrapping_add(vy.wrapping_mul(vy)) as f32;
    let [a, b] = colors.map(|c| [c >> 16, c >> 8, c].map(|v| v as u8 as f32 / 255.0));
    let (width, height, stride) = (layer.width, layer.height, layer.stride);
    let mut errors = vec![0f32; (height * stride).max(height * stride + height + 8)];
    let mut state = seed | 1;
    let mut random = || {
        state ^= state << 13;
        state ^= state >> 17;
        state ^= state << 5;
        state as f32 / u32::MAX as f32
    };
    for y in 0..height {
        for x in 0..width {
            let noise = (random() - random()) / 255.0;
            let dot = vx.wrapping_mul(x as i32 - from.0).wrapping_add(vy.wrapping_mul(y as i32 - from.1));
            let fraction = dot as f32 / magnitude;
            for c in 0..3 {
                let at = y * stride + x * 4 + c;
                let mut value = errors[at] + (a[c] + fraction * (b[c] - a[c]) + noise);
                if value > 1.0 {
                    value = 1.0;
                } else if value < 0.0 {
                    value = 0.0;
                }
                let whole = (value * 255.0).round();
                layer.pixels[at] = whole as u8;
                let error = value - whole / 255.0;
                let (right, below) = (x + 1 < width, y + 1 < height);
                if right {
                    errors[at + 4] += error * 7.0 / 16.0;
                }
                if below {
                    errors[at + height] += error * 5.0 / 16.0;
                    if right {
                        errors[at + height + 4] += error / 16.0;
                    }
                    if x > 0 {
                        errors[at + height - 4] += error * 3.0 / 16.0;
                    }
                }
            }
            layer.pixels[y * stride + x * 4 + 3] = 0xff;
        }
    }
    Some(())
}

/// Red first, multiplied by the transparency: a colour of Java as the bitmap keeps it.
fn premultiplied(argb: u32) -> [u8; 4] {
    let [b, g, r, a] = argb.to_le_bytes();
    let part = |v: u8| (v as u32 * a as u32 / 255) as u8;
    [part(r), part(g), part(b), a]
}

const MAX_PERIOD: usize = 256;

/// One tile of the slanting stripes beside a reply: background, a bar of the second colour and maybe one of the third.
pub fn reply_line(layer: &mut Layer, colors: [u32; 3], bar: i32, third: bool) -> Option<()> {
    let (width, period, bar) = (layer.width, layer.height, usize::try_from(bar).ok()?);
    if layer.format != RGBA || period > MAX_PERIOD || width > period || bar == 0 || bar > period {
        return None;
    }
    let mut colors = colors.map(premultiplied);
    if !third {
        colors[2] = [0; 4];
    }
    let gap = period.saturating_sub(if third { 2 * bar } else { bar });
    let color = |i: usize| colors[if i < gap { 0 } else if i < gap + bar { 1 } else { 2 }];
    // two periods in a row: every line of the tile is a piece of them
    let mut column = [[0u8; 4]; MAX_PERIOD * 2];
    for i in 0..period {
        let (now, next) = (color(i), color((i + 1) % period));
        column[i] = std::array::from_fn(|c| ((now[c] as u32 + next[c] as u32) / 2) as u8);
        column[i + period] = column[i];
    }
    for (y, line) in layer.lines().enumerate() {
        line.copy_from_slice(column[y..y + width].as_flattened());
    }
    Some(())
}

/// Three colours along a line or around a point, for the QR code backdrop.
struct Scene {
    radial: bool,
    at: (f32, f32),
    direction: (f32, f32),
    scale: f32,
    middle: f32,
    colors: [[f32; 3]; 3],
}

impl Scene {
    fn new(shape: &[f32], colors: &[i32]) -> Self {
        Scene {
            radial: shape[0] as i32 == 1,
            at: (shape[1], shape[2]),
            direction: (shape[3], shape[4]),
            scale: shape[5],
            middle: shape[6],
            colors: std::array::from_fn(|i| channels(colors[i])),
        }
    }

    #[inline(always)]
    fn color(&self, x: f32, y: f32) -> [f32; 3] {
        let (dx, dy) = (x - self.at.0, y - self.at.1);
        let t = if self.radial { (dx * dx + dy * dy).sqrt() * self.scale } else { (dx * self.direction.0 + dy * self.direction.1) * self.scale };
        let (t, m) = (t.clamp(0.0, 1.0), self.middle);
        let (a, b, k) = if t < m {
            (&self.colors[0], &self.colors[1], if m > 0.0 { t / m } else { 1.0 })
        } else {
            (&self.colors[1], &self.colors[2], if m < 1.0 { (t - m) / (1.0 - m) } else { 1.0 })
        };
        std::array::from_fn(|c| a[c] + (b[c] - a[c]) * k)
    }
}

fn channels(argb: i32) -> [f32; 3] {
    [argb >> 16, argb >> 8, argb].map(|v| v as u8 as f32)
}

/// The ring of a recolour wave: six distances and the opacity at each.
fn ring_alpha(at: &[f32], alpha: &[f32], d: f32) -> f32 {
    if d <= at[0] || d >= at[5] {
        return 0.0;
    }
    (1..6).find(|&i| d <= at[i]).map_or(0.0, |i| {
        let span = at[i] - at[i - 1];
        let k = if span > 0.0 { (d - at[i - 1]) / span } else { 1.0 };
        alpha[i - 1] + (alpha[i] - alpha[i - 1]) * k
    })
}

fn byte(v: f32) -> u8 {
    (v + 0.5).clamp(0.0, 255.0) as u8
}

/// The numbers of `Utilities.generateQrBackdrop`, already read from Java.
pub struct Backdrop<'a> {
    pub cell: f32,
    pub shapes: &'a [f32],
    pub colors: &'a [i32],
    /// Centre and radius of the wave, six distances of its ring, six opacities.
    pub wave: Option<&'a [f32]>,
}

pub fn qr_backdrop(back: &mut Layer, mut ring: Option<&mut Layer>, b: &Backdrop) -> Option<()> {
    let wave = b.wave;
    if back.format != RGBA || b.shapes.len() < if wave.is_some() { 14 } else { 7 } || b.colors.len() < if wave.is_some() { 7 } else { 3 } || wave.is_some_and(|w| w.len() < 15) {
        return None;
    }
    let first = Scene::new(b.shapes, b.colors);
    let second = wave.map(|w| (w, Scene::new(&b.shapes[7..], &b.colors[3..]), channels(b.colors[6])));
    let quarter = b.cell * 0.25;
    for (j, line) in back.lines().enumerate() {
        let y = j as f32 * b.cell;
        let mut ring_line = ring.as_mut().map(|r| &mut r.pixels[j * r.stride..]);
        for (i, out) in line.chunks_exact_mut(4).enumerate() {
            let x = i as f32 * b.cell;
            let mut color = first.color(x, y);
            if let Some((w, second, glow)) = &second {
                let (dx, dy) = (x - w[0], y - w[1]);
                let d = (dx * dx + dy * dy).sqrt();
                let k = ((w[2] - d) / b.cell + 0.5).clamp(0.0, 1.0);
                if k > 0.0 {
                    let new = second.color(x, y);
                    (0..3).for_each(|c| color[c] += (new[c] - color[c]) * k);
                }
                if let Some(line) = &mut ring_line {
                    // the rim is thinner than a point of this picture: its mean over the point
                    let at = |shift: f32| ring_alpha(&w[3..9], &w[9..15], d + shift * quarter);
                    let alpha = 0.25 * (at(-1.5) + at(-0.5) + at(0.5) + at(1.5));
                    line[i * 4..i * 4 + 4].copy_from_slice(&[byte(glow[0] * alpha), byte(glow[1] * alpha), byte(glow[2] * alpha), byte(255.0 * alpha)]);
                }
            }
            out.copy_from_slice(&[byte(color[0]), byte(color[1]), byte(color[2]), 0xff]);
        }
    }
    Some(())
}

const SEGMENTS: usize = 4;
const BINS: usize = 256;
pub const CURVES: usize = SEGMENTS * SEGMENTS * BINS * 4;

/// The brightness curves of the photo "Enhance": the picture is cut into 4×4 pieces, each with its own curve.
pub fn enhance_curves(hsv: &[u8], width: usize, height: usize, out: &mut [u8]) -> Option<()> {
    if width < SEGMENTS || height < SEGMENTS || hsv.len() < width.checked_mul(height)?.checked_mul(4)? || out.len() < CURVES {
        return None;
    }
    let area = ((width / SEGMENTS) * (height / SEGMENTS)) as f32;
    let limit = (1.25 * area / BINS as f32).max(1.0) as u32;
    let scale = 255.0 / area;
    let column = SEGMENTS as f32 / width as f32;
    let row = SEGMENTS as f32 / height as f32;
    let columns: Vec<usize> = (0..width).map(|x| ((x as f32 * column) as usize).min(SEGMENTS - 1)).collect();
    let mut counts = vec![[0u32; BINS]; SEGMENTS * SEGMENTS];
    for (y, line) in hsv.chunks_exact(width * 4).take(height).enumerate() {
        let first = ((y as f32 * row) as usize).min(SEGMENTS - 1) * SEGMENTS;
        for (p, column) in line.chunks_exact(4).zip(&columns) {
            counts[first + column][p[2] as usize] += 1;
        }
    }
    for (counts, out) in counts.iter_mut().zip(out.chunks_exact_mut(BINS * 4)) {
        let mut cut = 0;
        for c in counts.iter_mut() {
            cut += c.saturating_sub(limit);
            *c = (*c).min(limit);
        }
        let (share, rest) = (cut / BINS as u32, cut as usize % BINS);
        counts.iter_mut().enumerate().for_each(|(i, c)| *c += share + (i < rest) as u32);

        let lowest = counts.iter().position(|c| *c != 0).unwrap_or(BINS - 1).min(BINS - 1);
        let mut sum = 0;
        for c in &mut counts[lowest..] {
            sum += *c;
            *c = (sum as f32 * scale).min(255.0) as u32;
        }
        let (low, high) = (counts[lowest] as u8, counts[BINS - 1] as u8);
        out.chunks_exact_mut(4).zip(counts.iter()).for_each(|(o, c)| o.copy_from_slice(&[*c as u8, low, high, 255]));
    }
    Some(())
}

/// A number that differs from start to start, for the noise.
pub fn seed() -> u32 {
    static START: OnceLock<std::time::Instant> = OnceLock::new();
    START.get_or_init(std::time::Instant::now).elapsed().as_nanos() as u32 ^ 0x9e37_79b9
}

#[cfg(test)]
mod tests {
    use super::*;

    fn noise(len: usize) -> Vec<u8> {
        let mut state = 0x2545_f491u32;
        (0..len)
            .map(|_| {
                state ^= state << 13;
                state ^= state >> 17;
                state ^= state << 5;
                (state >> 11) as u8
            })
            .collect()
    }

    fn layer(pixels: &mut [u8], width: usize, height: usize, stride: usize, format: Format) -> Layer<'_> {
        Layer { pixels, width, height, stride, format }
    }

    /// The original blur written the plain way, column after column.
    fn original_blur(p: &mut [u8], w: usize, h: usize, r: usize, shift: u32) {
        let pass = |v: &[u64]| -> Vec<u64> {
            let (n, r1) = (v.len(), r + 1);
            let mut ball = (r as u64).wrapping_neg().wrapping_mul(v[0]);
            let mut sum = v[0].wrapping_mul((r1 * (r1 + 1) / 2) as u64);
            for i in 1..=r {
                sum = sum.wrapping_add(v[i] * (r1 - i) as u64);
                ball = ball.wrapping_add(v[i]);
            }
            (0..n)
                .map(|x| {
                    let out = sum >> shift;
                    let (s, e) = if x < r1 { (0, x + r1) } else if x < n - r1 { (x - r1, x + r1) } else { (x - r1, n - 1) };
                    ball = ball.wrapping_add(v[s]).wrapping_sub(v[x].wrapping_mul(2)).wrapping_add(v[e]);
                    sum = sum.wrapping_add(ball);
                    out
                })
                .collect()
        };
        let rows: Vec<Vec<u64>> = p.chunks(w * 4).map(|l| pass(&l.chunks(4).map(unpack8888).collect::<Vec<_>>()).iter().map(|v| v & LANES).collect()).collect();
        for x in 0..w {
            let column = pass(&(0..h).map(|y| rows[y][x]).collect::<Vec<_>>());
            for (y, v) in column.iter().enumerate() {
                pack8888(*v, &mut p[(y * w + x) * 4..][..4]);
            }
        }
    }

    #[test]
    fn quick_blur_is_the_original() {
        for (w, h, r, shift) in [(9, 9, 3, 4), (40, 25, 1, 2), (30, 60, 7, 6), (50, 40, 10, 6), (100, 100, 15, 6)] {
            let source = noise(w * h * 4);
            let (mut a, mut b) = (source.clone(), source);
            original_blur(&mut a, w, h, r, shift);
            quick_blur(&mut layer(&mut b, w, h, w * 4, RGBA), r as i32);
            assert_eq!(a, b, "{w}x{h}, radius {r}");
        }
    }

    #[test]
    fn quick_blur_leaves_what_the_original_leaves() {
        let source = noise(200 * 200 * 4);
        for (w, h, r) in [(200, 200, 3), (7, 30, 3), (30, 30, 2), (30, 30, 0), (30, 30, 16), (30, 30, -1)] {
            let mut p = source.clone();
            quick_blur(&mut layer(&mut p[..w * h * 4], w, h, w * 4, RGBA), r);
            assert!(p == source, "{w}x{h}, radius {r}");
        }
    }

    #[test]
    fn colours_of_565_survive() {
        let mut p: Vec<u8> = [0x1f, 0xf8].repeat(20 * 20);
        quick_blur(&mut layer(&mut p, 20, 20, 40, Format::Rgb565), 3);
        assert_eq!(p, [0x1f, 0xf8].repeat(20 * 20));
    }

    #[test]
    fn alpha_moves_between_formats() {
        let source = noise(5 * 3 * 4 + 8 * 2);
        let from = Source { pixels: &source[..28 * 2 + 20], width: 5, stride: 28, format: RGBA };
        let mut alpha = vec![9; 8 * 2 + 5];
        extract_alpha(&from, &mut layer(&mut alpha, 5, 3, 8, Format::Alpha8)).unwrap();
        for y in 0..3 {
            for x in 0..5 {
                assert_eq!(alpha[y * 8 + x], source[y * 28 + x * 4 + 3]);
            }
        }
        assert_eq!(alpha[5..8], [9; 3], "the end of a line is not a part of the picture");

        let from = Source { pixels: &[0, 100, 255], width: 3, stride: 3, format: Format::Alpha8 };
        let mut out = [7; 12];
        alpha_invert(&from, &mut layer(&mut out, 3, 1, 12, RGBA), 128).unwrap();
        assert_eq!(out, [0, 0, 0, 255, 0, 0, 0, 255 - 50, 0, 0, 0, 255 - 128]);
        assert!(copy(&from, &mut layer(&mut out, 3, 1, 12, RGBA)).is_none());
    }

    #[test]
    fn mixes() {
        let grey = [[0, 64, 128, 255], [255, 200, 10, 255]].concat();
        let from = Source { pixels: &grey, width: 2, stride: 8, format: RGBA };
        let mut out = [0; 8];
        soft_light(&from, &mut layer(&mut out, 2, 1, 8, RGBA), 0x00ff_ffff).unwrap();
        assert_eq!(out, grey[..]);
        soft_light(&from, &mut layer(&mut out, 2, 1, 8, RGBA), 0xffff_ffff).unwrap();
        assert_eq!((out[0], out[1], out[4]), (0, soft_light_channel(255, 64), 255));
        assert!(out[1] > 64);
        multiply(&from, &mut layer(&mut out, 2, 1, 8, RGBA), 0.5).unwrap();
        assert_eq!(out, [0, 32, 64, 255, 128, 100, 5, 255]);
    }

    #[test]
    fn average_and_invert() {
        let mut p = [[10, 20, 30, 255], [30, 40, 50, 255]].concat().repeat(8);
        assert_eq!(average(&layer(&mut p, 4, 4, 16, RGBA), 0, 0, 4, 4), 0xff14_1e28);
        assert_eq!(average(&layer(&mut p, 4, 4, 16, RGBA), 0, 0, 5, 4), 0);
        assert!(!needs_invert(&layer(&mut p, 4, 4, 16, RGBA)), "opaque");
        let mut dark = [[10, 10, 10, 255], [0, 0, 0, 0]].concat().repeat(8);
        assert!(needs_invert(&layer(&mut dark, 4, 4, 16, RGBA)));
        let mut empty = [0; 64];
        assert!(!needs_invert(&layer(&mut empty, 4, 4, 16, RGBA)));
    }

    #[test]
    fn dither_stays_near_the_gradient() {
        let mut p = vec![0; 60 * 90 * 4];
        dithered_gradient(&mut layer(&mut p, 60, 90, 240, RGBA), [0xff00_0000, 0xffff_8040], (0, 0), (0, 90), 5).unwrap();
        for (i, p) in p.chunks(4).enumerate() {
            let wanted = (i / 60) as f32 / 90.0 * 255.0;
            assert!((p[0] as f32 - wanted).abs() < 4.0, "{i}: {p:?}");
            assert_eq!(p[3], 255);
        }
    }

    #[test]
    fn stripes_are_slanting() {
        let mut p = vec![0; 6 * 12 * 4];
        reply_line(&mut layer(&mut p, 6, 12, 24, RGBA), [0xff00_0000, 0xffff_0000, 0xff00_ff00], 3, true).unwrap();
        for y in 0..12 {
            for x in 0..6 {
                assert_eq!(p[(y * 6 + x) * 4..][..4], p[(y + x) % 12 * 6 * 4..][..4]);
            }
        }
        assert_eq!(p[7 * 24..7 * 24 + 4], [255, 0, 0, 255]);
        assert!(reply_line(&mut layer(&mut p, 12, 6, 48, RGBA), [0; 3], 2, false).is_none());
    }

    #[test]
    fn backdrop_checks_its_numbers() {
        let mut p = vec![0; 4 * 4 * 4];
        let shapes = [0.0, 0.0, 0.0, 1.0, 0.0, 1.0 / 3.0, 0.5];
        let colors = [0xff00_0000u32 as i32, 0xff80_8080u32 as i32, -1];
        let mut b = Backdrop { cell: 1.0, shapes: &shapes, colors: &colors, wave: None };
        qr_backdrop(&mut layer(&mut p, 4, 4, 16, RGBA), None, &b).unwrap();
        assert_eq!((p[0], p[12]), (0, 255));
        b.wave = Some(&[0.0; 15]);
        assert!(qr_backdrop(&mut layer(&mut p, 4, 4, 16, RGBA), None, &b).is_none());
    }

    #[test]
    fn curves_grow() {
        let hsv = noise(33 * 21 * 4);
        let mut out = vec![0; CURVES];
        enhance_curves(&hsv, 33, 21, &mut out).unwrap();
        for piece in out.chunks(BINS * 4) {
            assert!(piece.chunks(4).zip(piece.chunks(4).skip(1)).all(|(a, b)| a[0] <= b[0]));
        }
        assert!(enhance_curves(&hsv, 34, 21, &mut out).is_none());
    }
}
