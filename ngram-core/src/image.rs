//! Blur and chat background gradient. Both give the same picture as the C++ code of Telegram they stand in for, except
//! that the original blur smeared the leftmost pixel over the top `radius` lines (a macro without brackets).

use std::cell::RefCell;

/// Pixels of a locked bitmap: `stride` bytes per line, four bytes per pixel.
pub struct Picture<'a> {
    pub pixels: &'a mut [u8],
    pub width: usize,
    pub height: usize,
    pub stride: usize,
}

impl<'a> Picture<'a> {
    /// None when the sizes do not fit the memory.
    pub fn new(pixels: &'a mut [u8], width: usize, height: usize, stride: usize) -> Option<Self> {
        let fits = width > 0 && height > 0 && stride >= width.checked_mul(4)? && pixels.len() >= stride.checked_mul(height - 1)?.checked_add(width * 4)?;
        fits.then_some(Picture { pixels, width, height, stride })
    }

    fn line(&mut self, y: usize) -> &mut [u8] {
        let start = y * self.stride;
        &mut self.pixels[start..start + self.width * 4]
    }
}

/// `sum / divisor`, exact for every sum below `256 * divisor`.
#[derive(Clone, Copy)]
struct Divider(u64);

impl Divider {
    fn new(divisor: u32) -> Self {
        Divider((1u64 << 40).div_ceil(divisor as u64))
    }

    #[inline(always)]
    fn apply(self, sum: u32) -> u8 {
        ((sum as u64 * self.0) >> 40) as u8
    }
}

/// The largest radius for which the sums and the divider stay exact.
const MAX_RADIUS: usize = 254;

/// Stack blur: every pixel becomes a mean of its neighbours whose weight falls evenly with the distance.
///
/// The columns go line by line, all at once, so the memory is read in order.
pub fn blur(picture: &mut Picture, radius: usize) {
    if radius == 0 {
        return;
    }
    let radius = radius.min(MAX_RADIUS);
    let (width, height) = (picture.width, picture.height);
    let line = width * 4;
    let divider = Divider::new(((radius + 1) * (radius + 1)) as u32);

    let mut rows = vec![0u8; line * height];
    for (y, out) in rows.chunks_exact_mut(line).enumerate() {
        blur_line(picture.line(y), out, radius, divider);
    }

    let row = |y: isize| {
        let y = y.clamp(0, height as isize - 1) as usize;
        &rows[y * line..(y + 1) * line]
    };
    let (mut sum, mut leaving, mut coming) = (vec![0u32; line], vec![0u32; line], vec![0u32; line]);
    let reach = radius as isize;
    for i in -reach..=reach {
        let weight = (reach + 1 - i.abs()) as u32;
        let side = if i > 0 { &mut coming } else { &mut leaving };
        for ((sum, side), &p) in sum.iter_mut().zip(side.iter_mut()).zip(row(i)) {
            *sum += p as u32 * weight;
            *side += p as u32;
        }
    }
    for y in 0..height as isize {
        for (out, &sum) in picture.line(y as usize).iter_mut().zip(&sum) {
            *out = divider.apply(sum);
        }
        let (old, new, next) = (row(y - reach), row(y + reach + 1), row(y + 1));
        let sums = sum.iter_mut().zip(leaving.iter_mut()).zip(coming.iter_mut());
        for (((sum, leaving), coming), ((&old, &new), &next)) in sums.zip(old.iter().zip(new).zip(next)) {
            *sum -= *leaving;
            *coming += new as u32;
            *sum += *coming;
            *leaving = *leaving + next as u32 - old as u32;
            *coming -= next as u32;
        }
    }
}

fn blur_line(source: &[u8], out: &mut [u8], radius: usize, divider: Divider) {
    let last = source.len() / 4 - 1;
    let pixel = |x: isize| -> [u32; 4] {
        let at = (x.max(0) as usize).min(last) * 4;
        let p: &[u8; 4] = source[at..at + 4].try_into().unwrap();
        p.map(u32::from)
    };
    let (mut sum, mut leaving, mut coming) = ([0u32; 4], [0u32; 4], [0u32; 4]);
    let reach = radius as isize;
    for i in -reach..=reach {
        let (p, weight) = (pixel(i), (reach + 1 - i.abs()) as u32);
        let side = if i > 0 { &mut coming } else { &mut leaving };
        for c in 0..4 {
            sum[c] += p[c] * weight;
            side[c] += p[c];
        }
    }
    for (x, out) in out.chunks_exact_mut(4).enumerate() {
        let x = x as isize;
        let (old, new, next) = (pixel(x - reach), pixel(x + reach + 1), pixel(x + 1));
        for c in 0..4 {
            out[c] = divider.apply(sum[c]);
            sum[c] -= leaving[c];
            coming[c] += new[c];
            sum[c] += coming[c];
            leaving[c] = leaving[c] + next[c] - old[c];
            coming[c] -= next[c];
        }
    }
}

const POINTS: [(f32, f32); 8] = [(0.80, 0.10), (0.60, 0.20), (0.35, 0.25), (0.25, 0.60), (0.20, 0.90), (0.40, 0.80), (0.65, 0.75), (0.75, 0.40)];

fn point(phase: usize, index: usize) -> (f32, f32) {
    let (x, y) = POINTS[(phase + index * 2) % 8];
    (x, 1.0 - y)
}

/// Where the pixels of a picture of one size lie after the swirl. The background is redrawn many times in one size.
struct Swirl {
    size: (usize, usize),
    x: Vec<f32>,
    y: Vec<f32>,
}

impl Swirl {
    fn new(width: usize, height: usize) -> Self {
        let (mut xs, mut ys) = (Vec::with_capacity(width * height), Vec::with_capacity(width * height));
        for y in 0..height {
            let dy = y as f32 / height as f32 - 0.5;
            for x in 0..width {
                let dx = x as f32 / width as f32 - 0.5;
                let factor = 0.35 * (dx * dx + dy * dy).sqrt();
                let (sin, cos) = (factor * factor * 0.8 * 8.0).sin_cos();
                xs.push((0.5 + dx * cos - dy * sin).clamp(0.0, 1.0));
                ys.push((0.5 + dx * sin + dy * cos).clamp(0.0, 1.0));
            }
        }
        Swirl { size: (width, height), x: xs, y: ys }
    }
}

thread_local! {
    static SWIRL: RefCell<Option<Swirl>> = const { RefCell::new(None) };
}

/// The chat background: three or four colours (ARGB, a zero fourth one is absent) that flow between eight points.
pub fn gradient(picture: &mut Picture, phase: usize, progress: f32, colors: [u32; 4]) {
    let phase = phase % 8;
    let count = if colors[3] == 0 { 3 } else { 4 };
    let spots: Vec<_> = (0..count)
        .map(|i| {
            let (from, to) = (point((phase + 1) % 8, i), point(phase, i));
            let [b, g, r, _] = colors[i].to_le_bytes().map(|c| c as f32 / 255.0);
            // the bitmap keeps red first
            (from.0 + (to.0 - from.0) * progress, from.1 + (to.1 - from.1) * progress, [r, g, b])
        })
        .collect();

    let (width, height) = (picture.width, picture.height);
    SWIRL.with_borrow_mut(|swirl| {
        if swirl.as_ref().is_none_or(|s| s.size != (width, height)) {
            *swirl = Some(Swirl::new(width, height));
        }
        let Some(swirl) = swirl else { return };
        // one line at a time and one array per value: the compiler turns these loops into vector code
        let mut lanes = [vec![0f32; width], vec![0f32; width], vec![0f32; width], vec![0f32; width]];
        for y in 0..height {
            let (xs, ys) = (&swirl.x[y * width..(y + 1) * width], &swirl.y[y * width..(y + 1) * width]);
            lanes.iter_mut().for_each(|lane| lane.fill(0.0));
            let [total, red, green, blue] = &mut lanes;
            for &(sx, sy, [r, g, b]) in &spots {
                for i in 0..width {
                    let (dx, dy) = (xs[i] - sx, ys[i] - sy);
                    let near = (0.9 - (dx * dx + dy * dy).sqrt()).max(0.0);
                    let near = near * near * near * near;
                    total[i] += near;
                    red[i] += near * r;
                    green[i] += near * g;
                    blue[i] += near * b;
                }
            }
            for (i, out) in picture.line(y).chunks_exact_mut(4).enumerate() {
                let scale = 255.0 / total[i];
                out.copy_from_slice(&[(red[i] * scale) as u8, (green[i] * scale) as u8, (blue[i] * scale) as u8, 0xff]);
            }
        }
    });
}

#[cfg(target_os = "android")]
pub mod bitmap {
    //! Access to the pixels of `android.graphics.Bitmap`.

    use super::Picture;
    use crate::pixels::{Format, Layer, Source};
    use jni::objects::JObject;
    use jni::JNIEnv;
    use std::ffi::{c_int, c_void};

    #[repr(C)]
    #[derive(Default)]
    struct Info {
        width: u32,
        height: u32,
        stride: u32,
        format: i32,
        flags: u32,
    }

    #[link(name = "jnigraphics")]
    extern "C" {
        fn AndroidBitmap_getInfo(env: *mut jni::sys::JNIEnv, bitmap: jni::sys::jobject, info: *mut Info) -> c_int;
        fn AndroidBitmap_lockPixels(env: *mut jni::sys::JNIEnv, bitmap: jni::sys::jobject, pixels: *mut *mut c_void) -> c_int;
        fn AndroidBitmap_unlockPixels(env: *mut jni::sys::JNIEnv, bitmap: jni::sys::jobject) -> c_int;
    }

    /// A locked bitmap; the pixels are unlocked with the drop, even after a panic.
    struct Lock<'a> {
        env: &'a JNIEnv<'a>,
        bitmap: &'a JObject<'a>,
        pixels: *mut u8,
        len: usize,
        width: usize,
        height: usize,
        stride: usize,
        format: Format,
    }

    impl<'a> Lock<'a> {
        fn new(env: &'a JNIEnv<'a>, bitmap: &'a JObject<'a>) -> Option<Self> {
            if bitmap.is_null() {
                return None;
            }
            let (mut info, mut pixels) = (Info::default(), std::ptr::null_mut());
            // SAFETY: a live reference to a bitmap and pointers to local variables
            unsafe {
                if AndroidBitmap_getInfo(env.get_raw(), bitmap.as_raw(), &mut info) != 0 {
                    return None;
                }
                let format = Format::from_id(info.format)?;
                let (width, height, stride) = (info.width as usize, info.height as usize, info.stride as usize);
                let line = width.checked_mul(format.size())?;
                if width == 0 || height == 0 || stride < line {
                    return None;
                }
                let len = stride.checked_mul(height - 1)?.checked_add(line)?;
                if AndroidBitmap_lockPixels(env.get_raw(), bitmap.as_raw(), &mut pixels) != 0 {
                    return None;
                }
                let lock = Lock { env, bitmap, pixels: pixels.cast(), len, width, height, stride, format };
                (!pixels.is_null()).then_some(lock)
            }
        }
    }

    impl Drop for Lock<'_> {
        fn drop(&mut self) {
            // SAFETY: made only after a successful lock of the same bitmap
            unsafe { AndroidBitmap_unlockPixels(self.env.get_raw(), self.bitmap.as_raw()) };
        }
    }

    /// Runs `work` on the locked pixels of any supported format. None when the bitmap does not suit.
    pub fn layer<T>(env: &JNIEnv, bitmap: &JObject, work: impl FnOnce(&mut Layer) -> Option<T>) -> Option<T> {
        let lock = Lock::new(env, bitmap)?;
        // SAFETY: the system gives `stride` bytes for every line of a locked bitmap, `len` counts them
        let pixels = unsafe { std::slice::from_raw_parts_mut(lock.pixels, lock.len) };
        work(&mut Layer { pixels, width: lock.width, height: lock.height, stride: lock.stride, format: lock.format })
    }

    /// Reads one bitmap and writes another of the same size. None also when both are the same bitmap.
    pub fn pair<T>(env: &JNIEnv, from: &JObject, to: &JObject, work: impl FnOnce(&Source, &mut Layer) -> Option<T>) -> Option<T> {
        if from.is_null() || env.is_same_object(from, to).ok()? {
            return None;
        }
        let (a, b) = (Lock::new(env, from)?, Lock::new(env, to)?);
        let apart = a.pixels as usize + a.len <= b.pixels as usize || b.pixels as usize + b.len <= a.pixels as usize;
        if !apart || (a.width, a.height) != (b.width, b.height) {
            return None;
        }
        // SAFETY: as in `layer`; the two pieces of memory do not meet
        let (source, target) = unsafe { (std::slice::from_raw_parts(a.pixels, a.len), std::slice::from_raw_parts_mut(b.pixels, b.len)) };
        let source = Source { pixels: source, width: a.width, stride: a.stride, format: a.format };
        work(&source, &mut Layer { pixels: target, width: b.width, height: b.height, stride: b.stride, format: b.format })
    }

    /// `layer` for the functions that know only four bytes per pixel.
    pub fn with<T>(env: &JNIEnv, bitmap: &JObject, work: impl FnOnce(&mut Picture) -> T) -> Option<T> {
        layer(env, bitmap, |l| {
            if l.format != Format::Rgba8888 {
                return None;
            }
            Some(work(&mut Picture::new(l.pixels, l.width, l.height, l.stride)?))
        })
    }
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

    /// The definition of the blur, one pass, without any running sums.
    fn slow(source: &[u8], count: usize, step: usize, radius: isize, at: usize, channel: usize, base: usize) -> u8 {
        let sum: u32 = (-radius..=radius)
            .map(|i| {
                let k = (at as isize + i).clamp(0, count as isize - 1) as usize;
                source[base + k * step + channel] as u32 * (radius + 1 - i.abs()) as u32
            })
            .sum();
        (sum / ((radius + 1) * (radius + 1)) as u32) as u8
    }

    #[test]
    fn blur_follows_its_definition() {
        for (width, height, pad, radius) in [(1, 1, 0, 3), (7, 5, 8, 1), (16, 9, 0, 4), (5, 40, 4, 12), (33, 3, 0, 50), (20, 20, 0, 254)] {
            let stride = width * 4 + pad;
            let source = noise(stride * height);
            let mut middle = source.clone();
            let mut expected = source.clone();
            for y in 0..height {
                for x in 0..width {
                    for c in 0..4 {
                        middle[y * stride + x * 4 + c] = slow(&source, width, 4, radius, x, c, y * stride);
                    }
                }
            }
            for y in 0..height {
                for x in 0..width {
                    for c in 0..4 {
                        expected[y * stride + x * 4 + c] = slow(&middle, height, stride, radius, y, c, x * 4);
                    }
                }
            }
            let mut actual = source.clone();
            blur(&mut Picture::new(&mut actual, width, height, stride).unwrap(), radius as usize);
            assert_eq!(actual, expected, "{width}x{height}, radius {radius}");
        }
    }

    #[test]
    fn divider_is_exact() {
        for radius in 1..=MAX_RADIUS as u32 {
            let divisor = (radius + 1) * (radius + 1);
            let divider = Divider::new(divisor);
            for q in 0..256u32 {
                for sum in [q * divisor, q * divisor + divisor - 1] {
                    assert_eq!(divider.apply(sum) as u32, sum / divisor);
                }
            }
        }
    }

    #[test]
    fn sizes_are_checked() {
        assert!(Picture::new(&mut [0; 15], 2, 2, 8).is_none());
        assert!(Picture::new(&mut [0; 16], 2, 2, 7).is_none());
        assert!(Picture::new(&mut [], 0, 0, 0).is_none());
        assert!(Picture::new(&mut [0; 16], 2, 2, 8).is_some());
    }

    #[test]
    fn gradient_of_one_colour_is_flat() {
        let mut pixels = vec![0; 40 * 50 * 4];
        gradient(&mut Picture::new(&mut pixels, 40, 50, 160).unwrap(), 3, 0.4, [0xff20_4080; 4]);
        for p in pixels.chunks(4) {
            for (value, wanted) in p.iter().zip([0x20, 0x40, 0x80, 0xff]) {
                assert!((*value as i32 - wanted).abs() <= 1, "{p:?}");
            }
        }
    }

    #[test]
    fn gradient_phases_meet() {
        // the end of one phase is the start of the next one
        let colors = [0xffdb_ddbb, 0xff6b_a587, 0xffd5_d88d, 0xff88_b884];
        let (mut a, mut b) = (vec![0; 30 * 30 * 4], vec![0; 30 * 30 * 4]);
        gradient(&mut Picture::new(&mut a, 30, 30, 120).unwrap(), 2, 0.0, colors);
        gradient(&mut Picture::new(&mut b, 30, 30, 120).unwrap(), 3, 1.0, colors);
        assert!(a.iter().zip(&b).all(|(a, b)| a.abs_diff(*b) <= 1));
    }
}
