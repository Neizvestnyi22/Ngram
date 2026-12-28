//! The order of the "For you" clips. Everything is counted on the phone from what the user watched; nothing is sent anywhere.

use crate::guess;

/// Numbers of one clip, in this order.
pub const FEATURES: usize = 18;
pub const CHANNEL: usize = 0; // how much the user likes the channel, 0 is unknown, negative is dislike
pub const WORDS: usize = 1; // the same for the words of the caption
pub const AGE: usize = 2; // hours since the post
pub const VIEWS: usize = 3;
const REACTIONS: usize = 4;
const COMMENTS: usize = 5;
const FORWARDS: usize = 6;
const USUAL: usize = 7; // how many views a post of the channel gets as a rule, 0 when unknown
const LOVED: usize = 8; // how many of the words the user asked for are in the caption
pub const JOINED: usize = 9; // 1 when the user already follows the channel
pub const WISH: usize = 10; // how well it fits what the user told the AI: from -1, not at all, to 1; 0 is unknown
pub const MOOD: usize = 11; // how the last few clips about the same were received, from -1 to 1
pub const LENGTH: usize = 12; // how much the user likes clips of this length, from -1 to 1
pub const SPEECH: usize = 13; // the same for the language of the caption
pub const QUALITY: usize = 14; // the place of the channel in the catalogue, from 0 to 1; 0.5 is unknown
pub const NEAR: usize = 15; // how close the channel is to the ones the user likes, from 0 to 1
pub const TAGS: usize = 16; // how many tags are in the caption, when they are not wanted; otherwise 0
pub const WAITED: usize = 17; // 1 for a channel that has not been on the screen for long, 0 for one that has just been

/// What the user has set, each from 0 to 1.
pub struct Weights {
    pub taste: f32,
    pub fresh: f32,
    pub popular: f32,
    pub variety: f32,
    pub explore: f32,
}

/// How many of the previous clips a channel or a topic must not repeat in.
const WINDOW: usize = 6;

pub fn popularity(f: &[f32]) -> f32 {
    let views = f[VIEWS].max(0.);
    let lively = (f[REACTIONS] + 2. * f[COMMENTS] + 3. * f[FORWARDS]).max(0.) / views.max(50.);
    let reach = ((1. + views).log10() / 7.).min(1.);
    // more views than the channel usually gets: people pass the post on. A new post has not had the time for all of them yet
    let grown = 1. - 0.9 * (-f[AGE].max(0.) / 10.).exp();
    let spread = if f[USUAL] > 0. { views / (f[USUAL] * grown) } else { 0. };
    0.5 * lively / (lively + 0.03) + 0.2 * reach + 0.3 * spread / (spread + 1.)
}

/// From 0 to 1, the same for the same clip and seed.
pub fn chance(seed: u64, index: usize) -> f32 {
    let mut z = seed.wrapping_add((index as u64 + 1).wrapping_mul(0x9E37_79B9_7F4A_7C15));
    z = (z ^ (z >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
    z = (z ^ (z >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
    ((z ^ (z >> 31)) >> 40) as f32 / (1u64 << 24) as f32
}

/// Places of the values among each other: 0 for the smallest, 1 for the largest, the same for equal ones.
fn places(values: &[f32]) -> Vec<f32> {
    let mut sorted = values.to_vec();
    sorted.sort_by(f32::total_cmp);
    if values.len() < 2 {
        return vec![0.5; values.len()];
    }
    let last = (values.len() - 1) as f32;
    values.iter().map(|v| {
        let below = sorted.partition_point(|x| x < v);
        let upto = sorted.partition_point(|x| x <= v);
        (below + upto).saturating_sub(1) as f32 / 2. / last
    }).collect()
}

/// Why a clip stands where it does.
#[derive(Clone, Copy, PartialEq, Debug)]
pub enum Reason { Mixed, Channel, Topic, Fresh, Popular, Unknown, Asked, Joined, Wish, Mood, Near }

fn unknown(f: &[f32]) -> bool {
    f[CHANNEL] == 0. && f[JOINED] == 0.
}

/// A slider at its end outweighs the others in the middle: that is what the user moves it for.
fn strength(w: f32) -> f32 {
    3. * w * w
}

/// `fresh` and `popular` are places among the clips of the choice, so that each slider has something to choose from.
fn score(f: &[f32], w: &Weights, fresh: f32, popular: f32, chance: f32) -> (f32, Reason) {
    let liking = (f[CHANNEL] / 3.).tanh();
    let topic = (f[WORDS] / 2.).tanh();
    // what the user turned down goes to the end even when they asked for more popular or newer clips
    let refusal = if f[CHANNEL] < 0. { 3. * liking } else { 0. } + if f[WORDS] < 0. { 1.2 * topic } else { 0. }
        + 5. * f[WISH].clamp(-1., 0.)
        - 2.5 * f[TAGS].clamp(0., 3.);
    // what this user has shown about it so far; close to zero as long as nothing is known
    let (expected, why) = guess::guess(f);
    let taste = strength(w.taste) * 0.9;
    let named = why[guess::IN_CHANNEL] + why[guess::IN_TOPIC] + why[guess::IN_MOOD] + why[guess::IN_NEAR];
    // what others think counts in full for what the user does not know yet, and half as much for what they have an opinion on
    let crowd = (0.45 * popular + 0.3 * popularity(f) + 0.25 * f[QUALITY].clamp(0., 1.)) * (1. - 0.5 * expected.abs());
    let parts = [
        (Reason::Asked, 2.5 * f[LOVED].clamp(0., 3.)),
        (Reason::Wish, 3. * f[WISH].clamp(0., 1.)),
        (Reason::Channel, taste * why[guess::IN_CHANNEL]),
        (Reason::Topic, taste * why[guess::IN_TOPIC]),
        (Reason::Mood, taste * why[guess::IN_MOOD]),
        (Reason::Near, taste * why[guess::IN_NEAR]),
        (Reason::Fresh, strength(w.fresh) * (0.6 * fresh + 0.4 * (-f[AGE].max(0.) / 60.).exp())),
        (Reason::Popular, strength(w.popular) * crowd),
        (Reason::Unknown, strength(w.explore) * (0.5 * chance + if unknown(f) { 0.5 } else { 0. })),
    ];
    let sum = parts.iter().map(|p| p.1).sum::<f32>() + taste * (expected - named) + refusal + 0.05 * chance
        // every channel gets its turn: the longer it has waited, the sooner it comes
        + 0.6 * f[WAITED].clamp(0., 1.)
        // a channel that people have turned down needs more than views to come first
        + 0.6 * (f[QUALITY].clamp(0., 1.) - 0.5);
    let (reason, _) = parts.into_iter().fold((Reason::Mixed, 0.4), |best, p| if p.1 > best.1 { p } else { best });
    let reason = if reason == Reason::Mixed && f[JOINED] > 0. { Reason::Joined } else { reason };
    (sum, reason)
}

/// The best order of the clips and, after it, the reason of each. `numbers` holds [FEATURES] values for each of the `channels`.
///
/// `topics` holds the topic of every clip, below zero when it has none, and after them the topics of the `recent` ones.
pub fn rank(numbers: &[f32], channels: &[i64], topics: &[i32], weights: &Weights, seed: u64, recent: &[i64]) -> Option<Vec<i32>> {
    let count = channels.len();
    if topics.len() != count + recent.len() || numbers.len() != count.checked_mul(FEATURES)? || numbers.iter().any(|n| !n.is_finite()) {
        return None;
    }
    let clips: Vec<&[f32]> = numbers.chunks_exact(FEATURES).collect();
    let fresh = places(&clips.iter().map(|f| -f[AGE]).collect::<Vec<_>>());
    let popular = places(&clips.iter().map(|f| popularity(f)).collect::<Vec<_>>());
    let scores: Vec<(f32, Reason)> = clips.iter().enumerate().map(|(i, f)| score(f, weights, fresh[i], popular[i], chance(seed, i))).collect();
    let mut left: Vec<usize> = (0..count).collect();
    let mut last: Vec<i64> = recent.to_vec();
    let mut about: Vec<i32> = topics[count..].to_vec();
    // every so often a place is kept for a channel the user has not met: without it the feed closes in on itself
    let trial = if weights.explore > 0. { (13. - 9. * weights.explore.min(1.)) as usize } else { usize::MAX };
    let mut order = Vec::with_capacity(count * 2);
    while !left.is_empty() {
        let tail = &last[last.len().saturating_sub(WINDOW)..];
        let topical = &about[about.len().saturating_sub(WINDOW)..];
        let place_for_new = (order.len() + 1) % trial == 0;
        let value = |i: usize| {
            let repeats: f32 = tail.iter().rev().enumerate().filter(|(_, c)| **c == channels[i]).map(|(back, _)| 0.8f32.powi(back as i32)).sum();
            // the same channel twice in a row only when there is nothing else, unless variety is switched off
            let twice = if weights.variety > 0. && tail.last() == Some(&channels[i]) { 6. } else { 0. };
            let same: f32 = if topics[i] < 0 { 0. } else { topical.iter().rev().enumerate().filter(|(_, t)| **t == topics[i]).map(|(back, _)| 0.75f32.powi(back as i32)).sum() };
            let new = if place_for_new && unknown(clips[i]) && scores[i].0 > -0.5 { 4. } else { 0. };
            scores[i].0 - strength(weights.variety) * (1.5 * repeats + 0.22 * same) - twice + new
        };
        // the first of equals, so that the order does not depend on how they were removed
        let (place, _) = left.iter().enumerate().fold((0, f32::NEG_INFINITY), |best, (place, &i)| {
            let v = value(i);
            if v > best.1 { (place, v) } else { best }
        });
        let i = left.remove(place);
        last.push(channels[i]);
        about.push(topics[i]);
        order.push(i as i32);
    }
    for at in 0..count {
        order.push(scores[order[at] as usize].1 as i32);
    }
    Some(order)
}

#[cfg(test)]
mod tests {
    use super::*;

    const EVEN: Weights = Weights { taste: 0.7, fresh: 0.5, popular: 0.4, variety: 0.6, explore: 0. };

    fn clip(channel: f32, words: f32, age: f32, views: f32, reactions: f32) -> Vec<f32> {
        vec![channel, words, age, views, reactions, 0., 0., 1000., 0., 0., 0., 0., 0., 0., 0.5, 0., 0., 0.]
    }

    /// Without topics.
    fn rank_plain(numbers: &[f32], channels: &[i64], w: &Weights, seed: u64, recent: &[i64]) -> Option<Vec<i32>> {
        rank(numbers, channels, &vec![-1; channels.len() + recent.len()], w, seed, recent)
    }

    fn order(clips: &[Vec<f32>], channels: &[i64], w: &Weights) -> Vec<i32> {
        let mut order = rank_plain(&clips.concat(), channels, w, 7, &[]).unwrap();
        order.truncate(channels.len());
        order
    }

    #[test]
    fn liked_first_and_refused_last() {
        let clips = [clip(0., 0., 5., 1000., 10.), clip(4., 0., 5., 1000., 10.), clip(-6., 0., 1., 90000., 9000.)];
        assert_eq!(order(&clips, &[1, 2, 3], &EVEN), [1, 0, 2]);
    }

    #[test]
    fn every_weight_does_what_it_says() {
        let clips = [clip(0., 0., 200., 50000., 5000.), clip(0., 0., 1., 100., 0.), clip(2., 2., 200., 100., 0.)];
        let only = |taste, fresh, popular| Weights { taste, fresh, popular, variety: 0., explore: 0. };
        assert_eq!(order(&clips, &[1, 2, 3], &only(1., 0., 0.))[0], 2);
        assert_eq!(order(&clips, &[1, 2, 3], &only(0., 1., 0.))[0], 1);
        assert_eq!(order(&clips, &[1, 2, 3], &only(0., 0., 1.))[0], 0);
    }

    /// Moving one slider of the usual settings from its start to its end changes what is on top.
    #[test]
    fn every_slider_is_felt_with_the_others_in_the_middle() {
        // 60 clips of 20 channels: the age, the views and the liking do not depend on each other
        let clips: Vec<Vec<f32>> = (0..60).map(|i| {
            let views = 200. * 1.13f32.powi((i * 37 % 60) as i32);
            clip(if i % 5 == 0 { 2. } else { 0. }, 0., (i * 7 % 60) as f32 * 6., views, views * 0.01 * (i * 37 % 60) as f32 / 10.)
        }).collect();
        // the liked channel posts more than the others
        let channels: Vec<i64> = (0..60).map(|i| if i % 5 == 0 { 0 } else { i % 20 }).collect();
        let usual = Weights { taste: 0.7, fresh: 0.5, popular: 0.6, variety: 0.7, explore: 0.3 };
        let top = |w: &Weights| order(&clips, &channels, w)[..12].to_vec();
        let mean = |top: &[i32], what: usize| top.iter().map(|&i| clips[i as usize][what]).sum::<f32>() / top.len() as f32;
        let with = |change: fn(&mut Weights, f32), value| {
            let mut w = Weights { ..usual };
            change(&mut w, value);
            top(&w)
        };
        assert!(mean(&with(|w, v| w.fresh = v, 1.), AGE) * 2. < mean(&with(|w, v| w.fresh = v, 0.), AGE));
        assert!(mean(&with(|w, v| w.popular = v, 1.), VIEWS) > 1.5 * mean(&with(|w, v| w.popular = v, 0.), VIEWS));
        assert!(mean(&with(|w, v| w.taste = v, 1.), CHANNEL) > 1.5 * mean(&with(|w, v| w.taste = v, 0.), CHANNEL));
        assert!(mean(&with(|w, v| w.explore = v, 1.), CHANNEL) < mean(&with(|w, v| w.explore = v, 0.), CHANNEL));
        let different = |top: Vec<i32>| top.iter().map(|&i| channels[i as usize]).collect::<std::collections::HashSet<_>>().len();
        assert!(different(with(|w, v| w.variety = v, 1.)) > different(with(|w, v| w.variety = v, 0.)));
    }

    #[test]
    fn a_channel_does_not_follow_itself() {
        let clips: Vec<Vec<f32>> = (0..30).map(|i| clip(if i < 10 { 6. } else { 0. }, 0., i as f32, 1000., 20.)).collect();
        let channels: Vec<i64> = (0..30).map(|i| if i < 10 { 1 } else { i / 5 }).collect();
        let order = order(&clips, &channels, &Weights { taste: 1., fresh: 0.5, popular: 0.5, variety: 0.1, explore: 0. });
        assert!(order[..19].windows(2).all(|w| channels[w[0] as usize] != channels[w[1] as usize]), "{order:?}");
        assert_eq!(rank_plain(&clips[0], &[1], &Weights { taste: 0., fresh: 0., popular: 1., variety: 0., explore: 0. }, 1, &[]).unwrap(), [0, Reason::Popular as i32]);
    }

    #[test]
    fn listens_to_the_wish() {
        let w = Weights { taste: 0.7, fresh: 0.5, popular: 0.6, variety: 0.7, explore: 0.3 };
        let row = |fit: f32, popular: f32| { let mut c = clip(0., 0., 3., 1000. * popular, 50. * popular); c[WISH] = fit; c };
        // 1 is what the user asked for, 2 is unknown and very popular, 3 is ruled out and the most popular
        let all = rank_plain(&[row(1., 1.), row(0., 5.), row(-1., 9.)].concat(), &[1, 2, 3], &w, 7, &[]).unwrap();
        assert_eq!(all[..3], [0, 1, 2]);
        assert_eq!(all[3], Reason::Wish as i32);
    }

    #[test]
    fn says_why() {
        let w = Weights { taste: 0.7, fresh: 0., popular: 0., variety: 0., explore: 0. };
        let mut asked = clip(0., 0., 1., 10., 0.);
        asked[LOVED] = 1.;
        let all = rank_plain(&[clip(5., 0., 1., 10., 0.), asked].concat(), &[1, 2], &w, 7, &[]).unwrap();
        assert_eq!(all, [1, 0, Reason::Asked as i32, Reason::Channel as i32]);
    }

    #[test]
    fn one_channel_does_not_take_the_whole_feed() {
        let mut clips = vec![clip(5., 1., 2., 5000., 400.); 5];
        clips.extend(vec![clip(0., 0., 20., 5000., 100.); 5]);
        let channels = [1, 1, 1, 1, 1, 2, 3, 4, 5, 6];
        let mixed = order(&clips, &channels, &Weights { variety: 1., ..EVEN });
        assert!(mixed[..5].iter().filter(|&&i| channels[i as usize] == 1).count() <= 3, "{mixed:?}");
        let alike = order(&clips, &channels, &Weights { variety: 0., ..EVEN });
        assert!(alike[..5].iter().all(|&i| channels[i as usize] == 1));
        // the channel that has just been on the screen waits as well
        let next = rank_plain(&clips.concat(), &channels, &Weights { variety: 1., ..EVEN }, 7, &[1, 1]).unwrap();
        assert_ne!(channels[next[0] as usize], 1);
    }

    #[test]
    fn tags_go_last_and_the_waiting_channel_first() {
        let with = |at: usize, value: f32| { let mut c = clip(0., 0., 5., 1000., 10.); c[at] = value; c };
        assert_eq!(order(&[with(TAGS, 3.), with(TAGS, 0.), with(WAITED, 1.)], &[1, 2, 3], &EVEN), [2, 1, 0]);
        // even a favourite channel does not lift a post full of tags above the usual ones
        let mut loved = clip(3., 0., 5., 1000., 10.);
        loved[TAGS] = 4.;
        assert_eq!(order(&[loved, with(TAGS, 0.)], &[1, 2], &EVEN), [1, 0]);
    }

    #[test]
    fn asked_words_lift_a_clip() {
        let mut asked = clip(0., 0., 100., 10., 0.);
        asked[LOVED] = 2.;
        assert_eq!(order(&[clip(3., 1., 1., 9000., 900.), asked], &[1, 2], &EVEN)[0], 1);
    }

    #[test]
    fn complete_and_repeatable() {
        let clips: Vec<Vec<f32>> = (0..120).map(|i| clip((i % 7) as f32 - 3., (i % 5) as f32 - 2., i as f32, (i * 97) as f32, i as f32)).collect();
        let channels: Vec<i64> = (0..120).map(|i| i % 11).collect();
        let w = Weights { explore: 1., ..EVEN };
        let first = order(&clips, &channels, &w);
        assert_eq!(first, order(&clips, &channels, &w));
        let mut all = first.clone();
        all.sort();
        assert_eq!(all, (0..120).collect::<Vec<i32>>());
        assert_ne!(first, rank_plain(&clips.concat(), &channels, &w, 8, &[]).unwrap()[..120]);
    }

    #[test]
    fn broken_input() {
        assert!(rank_plain(&[1.; 9], &[1], &EVEN, 0, &[]).is_none());
        assert!(rank_plain(&[f32::NAN; FEATURES], &[1], &EVEN, 0, &[]).is_none());
        assert_eq!(rank_plain(&[], &[], &EVEN, 0, &[]).unwrap(), Vec::<i32>::new());
        assert_eq!(order(&[clip(0., 0., -5., -9., -9.)], &[1], &EVEN), [0]);
    }

    #[test]
    fn topics_take_turns() {
        let clips: Vec<_> = (0..40).map(|i| clip(0., 0., 5. + i as f32, 1000., 10.)).collect();
        let channels: Vec<i64> = (0..40).collect();
        let topics: Vec<i32> = (0..40).map(|i| i % 10 / 5).collect();
        let most = |variety| {
            let order = rank(&clips.concat(), &channels, &topics, &Weights { variety, ..EVEN }, 3, &[]).unwrap();
            let kinds: Vec<i32> = order[..40].iter().map(|&i| topics[i as usize]).collect();
            kinds.chunk_by(|a, b| a == b).map(|run| run.len()).max().unwrap()
        };
        assert!(most(1.) <= 2 && most(0.) > 2, "{} {}", most(1.), most(0.));
    }

    #[test]
    fn new_channels_get_their_places() {
        // thirty clips of channels the user likes and ten of those they have never seen
        let clips: Vec<_> = (0..40).map(|i| clip(if i < 30 { 3. } else { 0. }, 0., 5., 1000., 10.)).collect();
        let channels: Vec<i64> = (0..40).collect();
        let new = |explore| {
            let w = Weights { taste: 0.9, explore, ..EVEN };
            rank_plain(&clips.concat(), &channels, &w, 3, &[]).unwrap()[..20].iter().filter(|i| **i >= 30).count()
        };
        assert_eq!(new(0.), 0);
        assert!(new(0.3) >= 1 && new(1.) >= 4, "{} {}", new(0.3), new(1.));
    }

    #[test]
    fn the_mood_and_the_neighbours_are_heard() {
        let with = |at: usize, value: f32| { let mut c = clip(0., 0., 5., 1000., 10.); c[at] = value; c };
        let clips = [with(MOOD, -0.8), with(MOOD, 0.), with(MOOD, 0.9), with(NEAR, 1.)];
        let all = rank_plain(&clips.concat(), &[1, 2, 3, 4], &EVEN, 7, &[]).unwrap();
        assert_eq!((all[0], all[4]), (2, Reason::Mood as i32));
        assert_eq!((all[1], all[3]), (3, 0));
        // with nothing newer around, the likeness is what it is shown for
        let old = |near: f32| { let mut c = with(NEAR, near); c[AGE] = 900.; c };
        let all = rank_plain(&[old(1.), old(0.)].concat(), &[1, 2], &Weights { taste: 1., fresh: 0., popular: 0., variety: 0., explore: 0. }, 7, &[]).unwrap();
        assert_eq!((all[0], all[2]), (0, Reason::Near as i32));
    }

    /// A viewer who likes two topics out of ten and is bored by the rest, with the usual settings. After three screens the feed
    /// has to be mostly about what they like, and still not only about that.
    #[test]
    fn a_viewer_soon_gets_what_they_like() {
        use crate::taste;
        let w = Weights { taste: 0.8, fresh: 0.5, popular: 0.6, variety: 0.7, explore: 0.3 };
        let (mut before, mut after, mut other) = (0, 0, 0);
        for viewer in 0..20u64 {
            let likes = |topic: usize| topic as u64 == viewer % 10 || topic as u64 == (viewer * 3 + 4) % 10;
            let (mut channels, mut topics, mut tries, mut moods) = ([0f32; 40], [0f32; 10], [0f32; 10], [0f32; 10]);
            let mut recent: Vec<usize> = Vec::new();
            for step in 0..60u64 {
                // forty channels, each about one topic; every time other posts of them are at hand
                let some: Vec<usize> = (0..40).filter(|c| chance(viewer * 1000 + step, *c) < 0.6).collect();
                let rows: Vec<Vec<f32>> = some.iter().map(|&c| {
                    let x = chance(viewer * 77 + step * 13, c);
                    let mut f = clip(channels[c], 4. * topics[c % 10] / (tries[c % 10] + 3.), x * 90., 500. + x * 20000., 20. + 300. * chance(step, c));
                    f[MOOD] = moods[c % 10];
                    f
                }).collect();
                let last = &recent[recent.len().saturating_sub(6)..];
                let about: Vec<i32> = some.iter().chain(last).map(|c| (c % 10) as i32).collect();
                let ids: Vec<i64> = some.iter().map(|&c| c as i64).collect();
                let past: Vec<i64> = last.iter().map(|&c| c as i64).collect();
                let seen = some[rank(&rows.concat(), &ids, &about, &w, viewer * 31 + step, &past).unwrap()[0] as usize];
                let topic = seen % 10;
                // nobody watches everything they like, and nobody leaves everything else
                let luck = chance(viewer * 7 + step, 99);
                let verdict = if likes(topic) == (luck < 0.85) { 0.5 } else { -0.45 };
                moods.iter_mut().for_each(|m| *m *= taste::FADE);
                moods[topic] = taste::mood(moods[topic], verdict);
                topics[topic] = topics[topic] * taste::KEPT + verdict;
                tries[topic] = tries[topic] * taste::KEPT + 1.;
                channels[seen] = taste::liking(channels[seen], verdict);
                recent.push(seen);
                match step {
                    0..=9 => before += likes(topic) as i32,
                    30..=59 => { after += likes(topic) as i32; other += !likes(topic) as i32 }
                    _ => {}
                }
            }
        }
        let share = after as f32 / (after + other) as f32;
        println!("liked at first {:.2}, later {share:.2}", before as f32 / 200.);
        assert!(share > 0.6 && share > 1.5 * before as f32 / 200., "{share}");
        assert!(other > 20);
    }
}
