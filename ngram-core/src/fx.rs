//! Effects for photos. A picture is a row of `0xAARRGGBB` values; every effect is a pure function of the picture, the
//! strength (0..1) and the seed, so the small preview and the full picture look alike: sizes are taken from the side.

type Rgb = [f32; 3];

pub const COUNT: i32 = 24;

struct Random(u32);

impl Random {
    fn next(&mut self) -> f32 {
        self.0 ^= self.0 << 13;
        self.0 ^= self.0 >> 17;
        self.0 ^= self.0 << 5;
        (self.0 >> 8) as f32 / (1u32 << 24) as f32
    }
}

fn split(p: u32) -> Rgb {
    [(p >> 16 & 255) as f32, (p >> 8 & 255) as f32, (p & 255) as f32]
}

fn join(alpha: u32, c: Rgb) -> u32 {
    let b = |v: f32| v.clamp(0.0, 255.0) as u32;
    alpha & 0xff00_0000 | b(c[0]) << 16 | b(c[1]) << 8 | b(c[2])
}

fn light(c: Rgb) -> f32 {
    0.299 * c[0] + 0.587 * c[1] + 0.114 * c[2]
}

fn mix(a: Rgb, b: Rgb, k: f32) -> Rgb {
    [a[0] + (b[0] - a[0]) * k, a[1] + (b[1] - a[1]) * k, a[2] + (b[2] - a[2]) * k]
}

/// Changes every dot by itself.
fn each(px: &mut [u32], w: usize, f: impl Fn(usize, usize, Rgb) -> Rgb) {
    for (i, p) in px.iter_mut().enumerate() {
        *p = join(*p, f(i % w, i / w, split(*p)));
    }
}

/// Between the colours of a scale: `at` is 0..1.
fn scale(stops: &[Rgb], at: f32) -> Rgb {
    let x = at.clamp(0.0, 1.0) * (stops.len() - 1) as f32;
    let i = (x as usize).min(stops.len() - 2);
    mix(stops[i], stops[i + 1], x - i as f32)
}

fn at(src: &[u32], w: usize, h: usize, x: i32, y: i32) -> u32 {
    src[y.clamp(0, h as i32 - 1) as usize * w + x.clamp(0, w as i32 - 1) as usize]
}

/// The mean colour of every tile and what `draw` makes of it for each dot of the tile.
fn tiles(px: &mut [u32], w: usize, h: usize, side: usize, draw: impl Fn(f32, f32, Rgb) -> Rgb) {
    let side = side.max(2);
    for ty in (0..h).step_by(side) {
        for tx in (0..w).step_by(side) {
            let (ex, ey) = ((tx + side).min(w), (ty + side).min(h));
            let (mut sum, mut n) = ([0f32; 3], 0f32);
            for y in ty..ey {
                for x in tx..ex {
                    let c = split(px[y * w + x]);
                    (0..3).for_each(|k| sum[k] += c[k]);
                    n += 1.0;
                }
            }
            let mean = [sum[0] / n, sum[1] / n, sum[2] / n];
            for y in ty..ey {
                for x in tx..ex {
                    let (u, v) = ((x - tx) as f32 / side as f32 * 2.0 - 1.0, (y - ty) as f32 / side as f32 * 2.0 - 1.0);
                    let i = y * w + x;
                    px[i] = join(px[i], draw(u, v, mean));
                }
            }
        }
    }
}

/// How fast the lightness changes at each dot, 0..1.
fn edges(px: &[u32], w: usize, h: usize) -> Vec<f32> {
    let grey: Vec<f32> = px.iter().map(|&p| light(split(p))).collect();
    let g = |x: i32, y: i32| grey[y.clamp(0, h as i32 - 1) as usize * w + x.clamp(0, w as i32 - 1) as usize];
    let mut out = Vec::with_capacity(px.len());
    for y in 0..h as i32 {
        for x in 0..w as i32 {
            let gx = g(x + 1, y - 1) + 2.0 * g(x + 1, y) + g(x + 1, y + 1) - g(x - 1, y - 1) - 2.0 * g(x - 1, y) - g(x - 1, y + 1);
            let gy = g(x - 1, y + 1) + 2.0 * g(x, y + 1) + g(x + 1, y + 1) - g(x - 1, y - 1) - 2.0 * g(x, y - 1) - g(x + 1, y - 1);
            out.push(((gx * gx + gy * gy).sqrt() / 512.0).min(1.0));
        }
    }
    out
}

/// `false` when the sizes or the effect are wrong; the picture is then left as it was.
pub fn apply(px: &mut [u32], w: usize, h: usize, kind: i32, k: f32, seed: u32) -> bool {
    if w < 4 || h < 4 || px.len() != w * h || !(0..COUNT).contains(&kind) {
        return false;
    }
    let k = if k.is_finite() { k.clamp(0.0, 1.0) } else { 0.5 };
    let unit = w.min(h) as f32 / 100.0;
    let mut rnd = Random(seed | 1);
    (0..4).for_each(|_| {
        rnd.next();
    });
    let (cx, cy) = (w as f32 / 2.0, h as f32 / 2.0);
    let far = (cx * cx + cy * cy).sqrt();
    match kind {
        // glitch: stripes that slip aside with the colours apart
        0 => {
            let src = px.to_vec();
            let mut y = 0;
            while y < h {
                let tall = ((1.0 + rnd.next() * 7.0) * unit).max(1.0) as usize;
                let slip = if rnd.next() < 0.25 + 0.5 * k { (rnd.next() - 0.5) * 30.0 * unit * k } else { 0.0 } as i32;
                let apart = (unit * 2.5 * k * rnd.next()) as i32;
                for yy in y..(y + tall).min(h) {
                    for x in 0..w {
                        let i = |d: i32| at(&src, w, h, (x as i32 + slip + d).rem_euclid(w as i32), yy as i32);
                        px[yy * w + x] = i(0) & 0xff00_ff00 | i(apart) & 0x00ff_0000 | i(-apart) & 0x0000_00ff;
                    }
                }
                y += tall;
            }
        }
        // melting: runs of light dots of each column are put in order
        1 => {
            let from = 235.0 - 175.0 * k;
            for x in 0..w {
                let mut y = 0;
                while y < h {
                    if light(split(px[y * w + x])) < from {
                        y += 1;
                        continue;
                    }
                    let start = y;
                    while y < h && light(split(px[y * w + x])) >= from {
                        y += 1;
                    }
                    let mut run: Vec<u32> = (start..y).map(|i| px[i * w + x]).collect();
                    run.sort_unstable_by_key(|&p| light(split(p)) as i32);
                    for (i, p) in run.into_iter().enumerate() {
                        px[(start + i) * w + x] = p;
                    }
                }
            }
        }
        // comics: dots of colour on paper
        2 => tiles(px, w, h, ((1.0 + 3.0 * k) * unit) as usize, |u, v, c| {
            let r = (1.0 - light(c) / 255.0).sqrt() * 1.25;
            if (u * u + v * v).sqrt() < r { mix(c, [20.0, 20.0, 30.0], 0.25) } else { [250.0, 246.0, 236.0] }
        }),
        // print of an old newspaper
        3 => {
            let turn = std::f32::consts::FRAC_PI_4;
            let step = std::f32::consts::PI / ((0.7 + 1.6 * k) * unit).max(1.5);
            each(px, w, |x, y, c| {
                let (x, y) = (x as f32, y as f32);
                let (a, b) = (x * turn.cos() + y * turn.sin(), y * turn.cos() - x * turn.sin());
                let net = (a * step).sin() * (b * step).sin();
                let v = if light(c) / 255.0 + net * 0.42 > 0.5 { 1.0 } else { 0.0 };
                mix([28.0, 26.0, 24.0], [238.0, 230.0, 210.0], v)
            })
        }
        // few colours with ordered dots, as on an old console
        4 => {
            const NET: [[f32; 4]; 4] = [[0.0, 8.0, 2.0, 10.0], [12.0, 4.0, 14.0, 6.0], [3.0, 11.0, 1.0, 9.0], [15.0, 7.0, 13.0, 5.0]];
            let levels = 6.0 - 4.0 * k;
            let dot = (unit * 0.6).max(1.0) as usize;
            let src = px.to_vec();
            each(px, w, |x, y, _| {
                let (gx, gy) = (x / dot, y / dot);
                let c = split(src[(gy * dot) * w + gx * dot]);
                let n = (NET[gy % 4][gx % 4] + 0.5) / 16.0 - 0.5;
                c.map(|v| ((v / 255.0 * levels + n).round() / levels).clamp(0.0, 1.0) * 255.0)
            })
        }
        5 => tiles(px, w, h, ((1.0 + 7.0 * k) * unit) as usize, |_, _, c| c),
        // six-sided tiles
        6 => {
            let side = ((1.2 + 4.0 * k) * unit).max(3.0);
            let (dx, dy) = (side * 3f32.sqrt(), side * 1.5);
            let src = px.to_vec();
            each(px, w, |x, y, _| {
                let (x, y) = (x as f32, y as f32);
                let mut best = (f32::MAX, 0.0, 0.0);
                let row = (y / dy).floor();
                for r in [row, row + 1.0] {
                    let off = if r as i32 & 1 == 1 { dx / 2.0 } else { 0.0 };
                    let c = ((x - off) / dx).round();
                    let (px, py) = (c * dx + off, r * dy);
                    let d = (px - x) * (px - x) + (py - y) * (py - y);
                    if d < best.0 {
                        best = (d, px, py);
                    }
                }
                let c = split(at(&src, w, h, best.1 as i32, best.2 as i32));
                if best.0.sqrt() > side * 0.84 { mix(c, [0.0; 3], 0.35) } else { c }
            })
        }
        // cassette: bands, smeared colour, noise
        7 => {
            let src = px.to_vec();
            let smear = (unit * (0.6 + 2.4 * k)) as i32 + 1;
            for y in 0..h {
                let wave = ((y as f32 / unit * 0.9).sin() * unit * 0.5 * k) as i32;
                let band = if (y as f32 / unit) as i32 % 2 == 0 { 0.92 } else { 1.0 };
                for x in 0..w {
                    let c = split(at(&src, w, h, x as i32 + wave, y as i32));
                    let r = split(at(&src, w, h, x as i32 + wave - smear, y as i32));
                    let b = split(at(&src, w, h, x as i32 + wave + smear, y as i32));
                    let n = (rnd.next() - 0.5) * 50.0 * k;
                    let i = y * w + x;
                    px[i] = join(px[i], [(r[0] * 0.7 + c[0] * 0.3 + n + 8.0) * band, (c[1] + n) * band, (b[2] * 0.7 + c[2] * 0.3 + n + 14.0) * band]);
                }
            }
        }
        // lines of a tube screen
        8 => {
            let step = (unit * 0.8).max(2.0);
            each(px, w, |x, y, c| {
                let line = 1.0 - k * 0.55 * (0.5 + 0.5 * (y as f32 / step * std::f32::consts::TAU).cos());
                let (u, v) = ((x as f32 - cx) / cx, (y as f32 - cy) / cy);
                let edge = 1.0 - 0.45 * k * (u * u + v * v).min(2.0) / 2.0;
                c.map(|p| p * line * edge * 1.12)
            })
        }
        // colours come apart towards the edges
        9 => {
            let src = px.to_vec();
            each(px, w, |x, y, c| {
                let (u, v) = (x as f32 - cx, y as f32 - cy);
                let s = 0.045 * k * ((u * u + v * v).sqrt() / far);
                let r = split(at(&src, w, h, (x as f32 + u * s) as i32, (y as f32 + v * s) as i32));
                let b = split(at(&src, w, h, (x as f32 - u * s) as i32, (y as f32 - v * s) as i32));
                [r[0], c[1], b[2]]
            })
        }
        // two colours
        10 => each(px, w, |_, _, c| mix(c, scale(&[[32.0, 12.0, 90.0], [255.0, 90.0, 110.0], [255.0, 226.0, 150.0]], light(c) / 255.0), 0.35 + 0.65 * k)),
        11 => each(px, w, |_, _, c| mix(c, scale(&[[4.0, 22.0, 60.0], [0.0, 140.0, 160.0], [210.0, 255.0, 235.0]], light(c) / 255.0), 0.35 + 0.65 * k)),
        // warmth seen by a thermal camera
        12 => each(px, w, |_, _, c| {
            mix(c, scale(&[[0.0, 0.0, 40.0], [60.0, 0.0, 150.0], [210.0, 20.0, 110.0], [255.0, 140.0, 0.0], [255.0, 250.0, 190.0]], light(c) / 255.0), 0.4 + 0.6 * k)
        }),
        // night vision
        13 => {
            for y in 0..h {
                for x in 0..w {
                    let i = y * w + x;
                    let (u, v) = ((x as f32 - cx) / far, (y as f32 - cy) / far);
                    let l = (light(split(px[i])) * 1.25 + 14.0 + (rnd.next() - 0.5) * 80.0 * k) * (1.0 - 0.9 * k * (u * u + v * v));
                    px[i] = join(px[i], [l * 0.22, l, l * 0.3]);
                }
            }
        }
        // glowing outlines on black
        14 => {
            let e = edges(px, w, h);
            for (i, p) in px.iter_mut().enumerate() {
                let c = split(*p);
                let top = c[0].max(c[1]).max(c[2]).max(1.0);
                let glow = (e[i] * (1.5 + 3.0 * k)).min(1.0);
                *p = join(*p, c.map(|v| v / top * 255.0 * glow + v * 0.12));
            }
        }
        // pencil
        15 => {
            let e = edges(px, w, h);
            for (i, p) in px.iter_mut().enumerate() {
                let l = light(split(*p));
                let v = 252.0 - (e[i] * (260.0 + 500.0 * k)).min(225.0) - (255.0 - l) * 0.12;
                *p = join(*p, [v, v, v * 0.985]);
            }
        }
        // cartoon: few tones and dark outlines
        16 => {
            let e = edges(px, w, h);
            let levels = 8.0 - 4.0 * k;
            for (i, p) in px.iter_mut().enumerate() {
                let c = split(*p).map(|v| (v / 255.0 * levels).round() / levels * 255.0);
                *p = join(*p, mix(mix(c, [light(c); 3], -0.35), [15.0; 3], ((e[i] - 0.22) * 6.0).clamp(0.0, 1.0)));
            }
        }
        // pressed metal
        17 => {
            let src = px.to_vec();
            let d = (unit * 0.25).max(1.0) as i32;
            each(px, w, |x, y, _| {
                let a = light(split(at(&src, w, h, x as i32 - d, y as i32 - d)));
                let b = light(split(at(&src, w, h, x as i32 + d, y as i32 + d)));
                let v = 128.0 + (b - a) * (0.7 + 1.5 * k);
                [v * 1.02, v, v * 0.96]
            })
        }
        // old photo
        18 => {
            for y in 0..h {
                for x in 0..w {
                    let i = y * w + x;
                    let c = split(px[i]);
                    let l = light(c);
                    let (u, v) = ((x as f32 - cx) / far, (y as f32 - cy) / far);
                    let edge = 1.0 - 0.75 * k * (u * u + v * v);
                    let n = (rnd.next() - 0.5) * 30.0 * k;
                    px[i] = join(px[i], mix(c, [l * 1.07 + 18.0, l * 0.93 + 8.0, l * 0.72], 0.5 + 0.5 * k).map(|v| (v + n) * edge));
                }
            }
        }
        // black and white film
        19 => {
            for i in 0..px.len() {
                let l = light(split(px[i])) / 255.0;
                let s = l * l * (3.0 - 2.0 * l);
                let v = (l + (s - l) * (0.4 + k)) * 255.0 + (rnd.next() - 0.5) * 46.0 * k;
                px[i] = join(px[i], [v; 3]);
            }
        }
        // letters of light: coarse dots of a display
        20 => tiles(px, w, h, ((1.0 + 3.0 * k) * unit) as usize, |u, v, c| {
            let d = (u * u + v * v).sqrt();
            c.map(|p| p * 1.25 * (1.15 - d).clamp(0.0, 1.0))
        }),
        // a drop on water
        21 => {
            let src = px.to_vec();
            each(px, w, |x, y, _| {
                let (u, v) = (x as f32 - cx, y as f32 - cy);
                let d = (u * u + v * v).sqrt().max(1.0);
                let s = (d / (unit * 3.2)).sin() * unit * 2.2 * k * (1.0 - d / far);
                split(at(&src, w, h, (x as f32 + u / d * s) as i32, (y as f32 + v / d * s) as i32))
            })
        }
        // looks through a drop of glass
        22 => {
            let src = px.to_vec();
            let r = w.min(h) as f32 * 0.5;
            each(px, w, |x, y, c| {
                let (u, v) = ((x as f32 - cx) / r, (y as f32 - cy) / r);
                let d = (u * u + v * v).sqrt();
                if d >= 1.0 {
                    return c.map(|p| p * (1.0 - 0.5 * k));
                }
                let bend = d.powf(1.2 * k);
                split(at(&src, w, h, (cx + u * bend * r) as i32, (cy + v * bend * r) as i32)).map(|p| p * (1.0 + 0.12 * k * (1.0 - d)))
            })
        }
        // half of the picture is the mirror of the other
        _ => {
            for y in 0..h {
                for x in w / 2..w {
                    px[y * w + x] = px[y * w + (w - 1 - x)];
                }
            }
            each(px, w, |_, _, c| mix(c, [light(c); 3], -0.6 * k));
        }
    }
    true
}

#[cfg(test)]
mod tests {
    use super::*;

    fn picture(w: usize, h: usize) -> Vec<u32> {
        (0..w * h).map(|i| 0xff00_0000 | ((i % w * 255 / w) as u32) << 16 | ((i / w * 255 / h) as u32) << 8 | ((i * 7) as u32 & 255)).collect()
    }

    #[test]
    fn every_effect_changes_the_picture_and_keeps_the_alpha() {
        for (w, h) in [(120, 90), (64, 200), (5, 4)] {
            for kind in 0..COUNT {
                let mut px = picture(w, h);
                px[0] &= 0x7fff_ffff;
                let was = px.clone();
                assert!(apply(&mut px, w, h, kind, 0.7, 5), "{kind}");
                if w > 60 {
                    assert_ne!(px, was, "effect {kind}");
                }
                if kind > 1 && kind < 23 {
                    assert!(px.iter().zip(&was).all(|(a, b)| a >> 24 == b >> 24), "alpha {kind}");
                }
            }
        }
    }

    #[test]
    fn the_same_seed_gives_the_same_picture() {
        for kind in 0..COUNT {
            let (mut a, mut b) = (picture(80, 60), picture(80, 60));
            apply(&mut a, 80, 60, kind, 1.0, 9);
            apply(&mut b, 80, 60, kind, 1.0, 9);
            assert_eq!(a, b, "{kind}");
        }
    }

    #[test]
    fn wrong_sizes_and_numbers_are_refused() {
        let mut px = picture(10, 10);
        let was = px.clone();
        assert!(!apply(&mut px, 10, 11, 0, 0.5, 1));
        assert!(!apply(&mut px, 10, 10, COUNT, 0.5, 1));
        assert!(!apply(&mut px, 10, 10, -1, 0.5, 1));
        assert!(!apply(&mut px[..4], 2, 2, 0, 0.5, 1));
        assert_eq!(px, was);
        assert!(apply(&mut px, 10, 10, 5, f32::NAN, 1));
    }
}
