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

/// What is left of a mood after every next clip.
pub const FADE: f32 = 0.9;

/// How clips about one topic are received lately, after one more `verdict`.
pub fn mood(before: f32, verdict: f32) -> f32 {
    if verdict.is_finite() { (before + 0.7 * verdict).clamp(-1., 1.) } else { before }
}

/// How much the user likes clips of one kind, by the length or by the language: the average of the verdicts, the last ones count more.
pub fn fit(before: f32, verdict: f32) -> f32 {
    if verdict.is_finite() { (before + 0.05 * (2. * verdict.clamp(-0.5, 0.5) - before)).clamp(-1., 1.) } else { before }
}

/// A liking after one more verdict. Tastes change: what goes against the old liking weighs more than what confirms it.
pub fn liking(before: f32, verdict: f32) -> f32 {
    let step = if verdict * before < 0. { 2. * verdict } else { verdict };
    if verdict.is_finite() { (before + step).clamp(-6., 6.) } else { before }
}

/// What is left of the sum and of the number of the verdicts about a topic before the next one: about the last twenty count.
pub const KEPT: f32 = 0.95;

#[cfg(test)]
mod tests {
    use super::*;
    use crate::clips::{chance, rank, Weights};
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

    /// How a made-up user is served: at random, by what was liked, or with the mood, the length and the turns of topics as well.
    #[derive(Clone, Copy, PartialEq)]
    enum Way { Blind, Liked, Guessed }

    /// A made-up user who likes 3 of 14 topics, cannot stand 3 others and leaves long clips scrolls 360 clips of a made-up
    /// Telegram. After 240 of them the user changes their mind about the topics. Returns the shares of liked and of disliked
    /// clips among the 120 before that, the same for the 48 that come after the first 24 with the new taste, and the part of
    /// a clip that is watched on the average.
    fn live(seed: u64, w: &Weights, way: Way) -> [f32; 5] {
        let mut step = 0;
        let mut next = || { step += 1; chance(seed.wrapping_mul(7919), step) };
        let (mut channels, mut topics) = (HashMap::<i64, f32>::new(), ([0f32; 14], [0f32; 14]));
        let mut moods = [0f32; 14];
        let mut lengths = [0f32; 2];
        let (mut pool, mut shown): (Vec<(i64, usize, f32, f32, f32)>, Vec<f32>) = (vec![], vec![]);
        let (mut part, mut recent, mut recent_topics, mut seen_part) = (0.5, vec![], vec![], 0.);
        for page in 0..60u64 {
            let turn = if page >= 40 { 3 } else { 0 };
            let liking = |topic: usize| match (topic + seed as usize + turn) % 14 { 0 | 5 | 9 => 1f32, 2 | 7 | 12 => -1., _ => 0. };
            let order = if way != Way::Blind { pick(&topics.0, &topics.1, w.explore, seed + page) } else { pick(&[0.; 14], &[0.; 14], 1., seed + page) };
            for &topic in &order[..4] {
                for _ in 0..8 {
                    // 15 channels of each topic; the age and the views say nothing about the taste
                    pool.push((topic as i64 * 100 + (next() * 15.) as i64, topic as usize, next() * 200., 200. * 10f32.powf(next() * 3.), if next() > 0.5 { 12_000. } else { 90_000. }));
                }
            }
            let mut rows: Vec<Vec<f32>> = Vec::with_capacity(pool.len());
            for (channel, topic, age, views, length) in &pool {
                let known = channels.get(channel).copied().unwrap_or(0.);
                let topical = 4. * topics.0[*topic] / (topics.1[*topic] + 3.);
                let (mood, fit) = if way == Way::Guessed { (moods[*topic], lengths[(*length > 60_000.) as usize]) } else { (0., 0.) };
                rows.push(vec![known, topical, *age, *views, views * 0.02, 0., 0., *views, 0., 0., 0., mood, fit, 0., 0.5, 0., 0., 0.]);
            }
            let ids: Vec<i64> = pool.iter().map(|p| p.0).collect();
            let kinds: Vec<i32> = pool.iter().map(|p| if way == Way::Guessed { p.1 as i32 } else { -1 }).chain(recent_topics.iter().copied()).collect();
            let best = rank(&rows.concat(), &ids, &kinds, w, seed * 31 + page, &recent).unwrap();
            let mut take: Vec<usize> = best[..6].iter().map(|&i| i as usize).collect();
            for &i in &take {
                let (channel, topic, .., length) = pool[i];
                recent.push(channel);
                recent_topics.push(if way == Way::Guessed { topic as i32 } else { -1 });
                let liked = liking(topic);
                shown.push(liked);
                // even the liked is sometimes left at once, and the disliked watched
                let long = length > 60_000.;
                let watched = length * (0.5 + 0.35 * liked - if long { 0.25 } else { 0. } + 0.5 * (next() - 0.5)).clamp(0.02, 1.);
                seen_part += watched / length / 360.;
                let v = verdict(watched, length, part);
                part = usual(part, watched, length);
                if way != Way::Blind {
                    let c = channels.entry(channel).or_default();
                    if way == Way::Guessed {
                        *c = super::liking(*c, v);
                        topics.0[topic] = topics.0[topic] * KEPT + v;
                        topics.1[topic] = topics.1[topic] * KEPT + 1.;
                    } else {
                        *c = (*c + v).clamp(-6., 6.);
                        topics.0[topic] += v;
                        topics.1[topic] += 1.;
                    }
                    moods.iter_mut().for_each(|m| *m *= FADE);
                    moods[topic] = mood(moods[topic], v);
                    lengths[long as usize] = fit(lengths[long as usize], v);
                }
            }
            take.sort();
            for i in take.into_iter().rev() { pool.remove(i); }
            pool.reverse();
            pool.truncate(150);
            pool.reverse();
        }
        let share = |from: usize, to: usize, what: f32| shown[from..to].iter().filter(|l| **l == what).count() as f32 / (to - from) as f32;
        [share(120, 240, 1.), share(120, 240, -1.), share(264, 312, 1.), share(264, 312, -1.), seen_part]
    }

    fn lives(w: &Weights, way: Way) -> [f32; 5] {
        const LIVES: u64 = 28;
        let mut all = [0f32; 5];
        for seed in 1..=LIVES {
            for (sum, one) in all.iter_mut().zip(live(seed, w, way)) { *sum += one / LIVES as f32; }
        }
        all
    }

    #[test]
    fn the_feed_learns_the_user() {
        let balanced = Weights { taste: 0.8, fresh: 0.5, popular: 0.6, variety: 0.7, explore: 0.3 };
        let mine = Weights { taste: 1., fresh: 0.4, popular: 0.3, variety: 0.5, explore: 0.1 };
        let discover = Weights { taste: 0.2, fresh: 0.4, popular: 0.5, variety: 0.9, explore: 1. };
        let ways = [(&balanced, Way::Blind), (&balanced, Way::Liked), (&balanced, Way::Guessed), (&mine, Way::Liked), (&mine, Way::Guessed), (&discover, Way::Guessed)];
        let all: Vec<[f32; 5]> = std::thread::scope(|s| ways.map(|(w, way)| s.spawn(move || lives(w, way))).into_iter().map(|t| t.join().unwrap()).collect());
        println!("liked, disliked; the same after a change of mind; the part watched");
        for (name, one) in ["blind", "balanced", "balanced, guesses", "to my taste", "to my taste, guesses", "discoveries"].iter().zip(&all) {
            println!("{name:22} {one:.2?}");
        }
        let (blind, usual, new, taste, best, wide) = (all[0], all[1], all[2], all[3], all[4], all[5]);
        assert!(new[0] > 2. * blind[0] && new[1] < 0.5 * blind[1]);
        // as good as before while the taste stays the same, and quicker to follow when it changes: the version with everything
        // counted twice came to 0.57
        assert!(new[0] > usual[0] - 0.05 && new[2] > usual[2] + 0.08 && new[2] > 0.57 && new[4] > usual[4]);
        assert!(best[0] > taste[0] - 0.03 && best[2] > 1.4 * taste[2] && best[4] > taste[4]);
        // somebody who asks for discoveries still sees more of what they like than by chance
        assert!(wide[0] > blind[0] && wide[0] < new[0]);
    }
}
