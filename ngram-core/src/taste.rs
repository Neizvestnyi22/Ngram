//! What watching a clip says about it, and which topics to look for next. Counted on the phone, see also clips.rs.

/// From dislike to liking, after `watched` ms of a clip `length` ms long (0 for photos). `usual` is the part of a clip this
/// user watches as a rule: somebody who always leaves early does not dislike everything.
pub fn verdict(watched: f32, length: f32, usual: f32) -> f32 {
    if !(watched.is_finite() && length.is_finite() && usual.is_finite()) || watched < 0. {
        return 0.;
    }
    if length <= 0. {
        return ((watched - 2500.) / 8000.).clamp(-0.25, 0.5);
    }
    let part = watched / length;
    if watched < 2000. && part < 0.5 {
        return -0.5;
    }
    // a long video says as much with half a minute as a short one with its end
    let part = part.max((watched / 60_000.).min(1.) * 0.9);
    if part >= 1.8 {
        return 1.;
    }
    ((part.min(1.2) - usual.clamp(0.15, 0.85)) * 1.1).clamp(-0.4, 0.8)
}

/// The usual part after one more clip.
pub fn usual(before: f32, watched: f32, length: f32) -> f32 {
    if length <= 0. || !(watched >= 0.) || !before.is_finite() {
        return before;
    }
    (before + ((watched / length).min(1.) - before) * 0.06).clamp(0.15, 0.85)
}

/// Which topics to ask for, the best first. `scores` are the sums of the verdicts, `tries` how many there were. The less is
/// known about a topic the more it is worth a try; `explore` is the slider, from 0 to 1.
pub fn pick(scores: &[f32], tries: &[f32], explore: f32, seed: u64) -> Vec<i32> {
    if scores.len() != tries.len() || scores.iter().chain(tries).any(|v| !v.is_finite()) {
        return (0..scores.len() as i32).collect();
    }
    let all: f32 = tries.iter().map(|t| t.max(0.)).sum();
    let values: Vec<f32> = scores.iter().zip(tries).enumerate().map(|(i, (score, tries))| {
        let tries = tries.max(0.);
        let doubt = ((all + 2.).ln() / (tries + 1.)).sqrt();
        score / (tries + 3.) + doubt * (0.12 + 0.35 * explore.clamp(0., 1.)) + 0.12 * crate::clips::chance(seed, i)
    }).collect();
    let mut order: Vec<i32> = (0..scores.len() as i32).collect();
    order.sort_by(|a, b| values[*b as usize].total_cmp(&values[*a as usize]));
    order
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::clips::{chance, rank, Weights, FEATURES};
    use std::collections::HashMap;

    #[test]
    fn verdicts() {
        assert!(verdict(900., 20_000., 0.5) < -0.4);
        assert!(verdict(20_000., 20_000., 0.5) > 0.4);
        assert_eq!(verdict(45_000., 20_000., 0.5), 1.);
        // the same half of a clip: much for an impatient user, little for a patient one
        assert!(verdict(10_000., 20_000., 0.2) > 0.2 && verdict(10_000., 20_000., 0.8) < -0.2);
        // a minute of a long video is not a refusal
        assert!(verdict(60_000., 900_000., 0.5) > 0.3);
        assert!(verdict(800., 0., 0.5) < 0. && verdict(9000., 0., 0.5) > 0.3);
        assert_eq!(verdict(f32::NAN, 1., 0.5), 0.);
        // a very short clip that was watched to the end is not a refusal
        assert!(verdict(1500., 1500., 0.5) > 0.);
    }

    #[test]
    fn usual_follows_the_user() {
        let mut u = 0.5;
        for _ in 0..100 { u = usual(u, 2000., 20_000.) }
        assert!(u < 0.2);
        assert_eq!(usual(0.5, 5000., 0.), 0.5);
    }

    #[test]
    fn picks_what_is_liked_but_tries_the_rest() {
        let order = pick(&[8., -5., 0., 0.2], &[12., 12., 0., 12.], 0.3, 1);
        assert_eq!(*order.last().unwrap(), 1);
        assert!(order[..2].contains(&0) && order[..2].contains(&2), "{order:?}");
        assert_eq!(pick(&[1.], &[], 0., 1), [0]);
    }

    /// A made-up user who likes 3 of 14 topics and cannot stand 3 others scrolls 240 clips of a made-up Telegram.
    /// Returns the share of liked and of disliked clips among the last 120.
    fn live(seed: u64, w: &Weights, learns: bool) -> (f32, f32) {
        let mut step = 0;
        let mut next = || { step += 1; chance(seed.wrapping_mul(7919), step) };
        let liking = |topic: usize| match (topic + seed as usize) % 14 { 0 | 5 | 9 => 1f32, 2 | 7 | 12 => -1., _ => 0. };
        let (mut channels, mut topics) = (HashMap::<i64, f32>::new(), ([0f32; 14], [0f32; 14]));
        let (mut pool, mut shown): (Vec<(i64, usize, f32, f32)>, Vec<f32>) = (vec![], vec![]);
        let (mut part, mut recent) = (0.5, vec![]);
        for page in 0..40u64 {
            let order = if learns { pick(&topics.0, &topics.1, w.explore, seed + page) } else { pick(&[0.; 14], &[0.; 14], 1., seed + page) };
            for &topic in &order[..3] {
                for _ in 0..8 {
                    // 15 channels of each topic; the age and the views say nothing about the taste
                    pool.push((topic as i64 * 100 + (next() * 15.) as i64, topic as usize, next() * 200., 200. * 10f32.powf(next() * 3.)));
                }
            }
            let mut numbers = Vec::with_capacity(pool.len() * FEATURES);
            for (channel, topic, age, views) in &pool {
                let known = channels.get(channel).copied().unwrap_or(0.);
                let topical = 2. * topics.0[*topic] / (topics.1[*topic] + 3.);
                numbers.extend([known, topical * 2., *age, *views, views * 0.02, 0., 0., *views, 0., 0., 0.]);
            }
            let ids: Vec<i64> = pool.iter().map(|p| p.0).collect();
            let best = rank(&numbers, &ids, w, seed * 31 + page, &recent).unwrap();
            let mut take: Vec<usize> = best[..6].iter().map(|&i| i as usize).collect();
            for &i in &take {
                let (channel, topic, ..) = pool[i];
                recent.push(channel);
                let liked = liking(topic);
                shown.push(liked);
                // even the liked is sometimes left at once, and the disliked watched
                let length = 8000. + 40_000. * next();
                let watched = length * (0.45 + 0.4 * liked + 0.5 * (next() - 0.5)).clamp(0.02, 1.);
                let v = verdict(watched, length, part);
                part = usual(part, watched, length);
                if learns {
                    let c = channels.entry(channel).or_default();
                    *c = (*c + v).clamp(-6., 6.);
                    topics.0[topic] += v;
                    topics.1[topic] += 1.;
                }
            }
            take.sort();
            for i in take.into_iter().rev() { pool.remove(i); }
        }
        let last = &shown[120..];
        let share = |what: f32| last.iter().filter(|l| **l == what).count() as f32 / last.len() as f32;
        (share(1.), share(-1.))
    }

    fn lives(w: &Weights, learns: bool) -> (f32, f32) {
        const LIVES: u64 = 14;
        let all: Vec<_> = (1..=LIVES).map(|seed| live(seed, w, learns)).collect();
        (all.iter().map(|l| l.0).sum::<f32>() / LIVES as f32, all.iter().map(|l| l.1).sum::<f32>() / LIVES as f32)
    }

    #[test]
    fn the_feed_learns_the_user() {
        let balanced = Weights { taste: 0.7, fresh: 0.5, popular: 0.6, variety: 0.7, explore: 0.3 };
        let mine = Weights { taste: 1., fresh: 0.4, popular: 0.3, variety: 0.5, explore: 0.1 };
        let discover = Weights { taste: 0.2, fresh: 0.4, popular: 0.5, variety: 0.9, explore: 1. };
        let (blind, usual, taste, new) = std::thread::scope(|s| {
            let all = [(&balanced, false), (&balanced, true), (&mine, true), (&discover, true)].map(|(w, learns)| s.spawn(move || lives(w, learns)));
            let [a, b, c, d] = all.map(|t| t.join().unwrap());
            (a, b, c, d)
        });
        println!("liked / disliked: does not learn {blind:.2?}, balanced {usual:.2?}, to my taste {taste:.2?}, discoveries {new:.2?}");
        assert!(usual.0 > 2. * blind.0 && usual.1 < 0.5 * blind.1);
        assert!(taste.0 > usual.0);
        // discoveries stay discoveries
        assert!(new.0 < usual.0 && new.0 > blind.0);
    }
}
