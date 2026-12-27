//! Guesses, before a clip is shown, how this user will receive it: a formula over the signs of the clip and what the user has
//! done so far. Nothing is trained here, and nothing leaves the phone.

use crate::clips::*;

pub const INPUTS: usize = 13;

/// What each input means, in this order; the first is the same for every clip.
pub const IN_CHANNEL: usize = 1;
pub const IN_TOPIC: usize = 2;
pub const IN_MOOD: usize = 3;
pub const IN_NEAR: usize = 4;

/// What each sign is worth. The numbers are chosen by hand and are the same for everyone: what differs between users is only
/// what they themselves have watched, liked and left.
pub const WORTH: [f32; INPUTS] = [0., 1.5, 1.2, 1.3, 0.7, 0.8, 0.7, 0.7, 0.2, 0.5, 1.2, -0.15, 0.3];

pub fn inputs(f: &[f32]) -> [f32; INPUTS] {
    [
        1.,
        (f[CHANNEL] / 3.).tanh(),
        (f[WORDS] / 2.).tanh(),
        f[MOOD].clamp(-1., 1.),
        f[NEAR].clamp(0., 1.),
        f[LENGTH].clamp(-1., 1.),
        f[SPEECH].clamp(-1., 1.),
        popularity(f) - 0.45,
        (-f[AGE].max(0.) / 72.).exp() - 0.4,
        f[QUALITY].clamp(0., 1.) - 0.5,
        f[WISH].clamp(-1., 1.),
        if f[CHANNEL] == 0. && f[JOINED] == 0. { 1. } else { 0. },
        f[JOINED].clamp(0., 1.),
    ]
}

/// From -1, will leave at once, to 1, will watch to the end; and what each input has added to it.
pub fn guess(f: &[f32]) -> (f32, [f32; INPUTS]) {
    let x = inputs(f);
    let z: f32 = WORTH.iter().zip(&x).map(|(w, x)| w * x).sum();
    let all = (z / 2.).tanh();
    let share = if z.abs() < 1e-3 { 0.5 } else { all / z };
    let mut parts = [0f32; INPUTS];
    for i in 0..INPUTS {
        parts[i] = WORTH[i] * x[i] * share;
    }
    (all, parts)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn clip(change: impl Fn(&mut [f32])) -> Vec<f32> {
        let mut f = vec![0., 0., 24., 1000., 10., 0., 0., 1000., 0., 0., 0., 0., 0., 0., 0.5, 0.];
        assert_eq!(f.len(), FEATURES);
        change(&mut f);
        f
    }

    #[test]
    fn the_parts_make_the_whole() {
        let f = clip(|f| { f[CHANNEL] = 2.; f[MOOD] = -0.6; f[NEAR] = 0.4 });
        let (all, parts) = guess(&f);
        assert!((all - parts.iter().sum::<f32>()).abs() < 1e-4);
    }

    #[test]
    fn every_sign_pulls_the_right_way() {
        let base = guess(&clip(|_| ())).0;
        for at in [CHANNEL, WORDS, MOOD, NEAR, LENGTH, SPEECH, WISH] {
            assert!(guess(&clip(|f| f[at] = 1.)).0 > base, "{at}");
        }
        for at in [CHANNEL, WORDS, MOOD, LENGTH, SPEECH, WISH] {
            assert!(guess(&clip(|f| f[at] = -1.)).0 < base, "{at}");
        }
    }
}
