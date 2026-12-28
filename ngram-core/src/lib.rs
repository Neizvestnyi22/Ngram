//! Native side of `org.ngram.core.NgramCore`. A failure never crosses into Java as a crash: every call falls back to an empty result.

pub mod answers;
pub mod ban;
pub mod clips;
pub mod font;
pub mod fx;
pub mod guess;
pub mod hearing;
pub mod image;
pub mod link;
pub mod measures;
pub mod money;
pub mod pixels;
pub mod plugmeta;
pub mod sound;
pub mod studio;
pub mod tags;
pub mod taste;
pub mod topics;
pub mod voice;
pub mod words;

use jni::objects::{JByteArray, JClass, JFloatArray, JIntArray, JLongArray, JObject, JObjectArray, JShortArray, JString};
use jni::sys::{jboolean, jfloat, jint, jlong};
use jni::JNIEnv;
use std::panic::{catch_unwind, AssertUnwindSafe};

fn safe<T>(f: impl FnOnce() -> Option<T>) -> Option<T> {
    catch_unwind(AssertUnwindSafe(f)).ok().flatten()
}

fn string(env: &mut JNIEnv, s: &JString) -> Option<String> {
    env.get_string(s).ok().map(Into::into)
}

fn strings(env: &mut JNIEnv, list: &JObjectArray) -> Option<Vec<String>> {
    (0..env.get_array_length(list).ok()?)
        .map(|i| {
            let item = env.get_object_array_element(list, i).ok()?;
            // released at once: a long list would overflow the table of local references
            let item = env.auto_local(JString::from(item));
            string(env, &item)
        })
        .collect()
}

fn ints<'a>(env: &mut JNIEnv<'a>, values: &[jint]) -> Option<JIntArray<'a>> {
    let out = env.new_int_array(values.len() as jint).ok()?;
    env.set_int_array_region(&out, 0, values).ok()?;
    Some(out)
}

fn shorts<'a>(env: &mut JNIEnv<'a>, values: &[i16]) -> Option<JShortArray<'a>> {
    let out = env.new_short_array(values.len() as jint).ok()?;
    env.set_short_array_region(&out, 0, values).ok()?;
    Some(out)
}

#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeBan<'a>(mut env: JNIEnv<'a>, _: JClass<'a>, text: JString<'a>, words: JObjectArray<'a>, similar: jboolean) -> JIntArray<'a> {
    safe(|| {
        let text = string(&mut env, &text)?;
        let rules: Vec<_> = strings(&mut env, &words)?.iter().map(|w| ban::Rule::new(w, similar != 0)).collect();
        let flat: Vec<jint> = ban::find(&text, &rules).into_iter().flat_map(|(s, e)| [s as jint, e as jint]).collect();
        ints(&mut env, &flat)
    })
    .unwrap_or_default()
}

/// One line per price: start, end, amount, code.
#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativePrices<'a>(mut env: JNIEnv<'a>, _: JClass<'a>, text: JString<'a>) -> JString<'a> {
    safe(|| {
        let text = string(&mut env, &text)?;
        let lines: Vec<String> = money::find(&text).iter().map(|p| format!("{} {} {} {}", p.start, p.end, p.amount, p.code)).collect();
        env.new_string(lines.join("\n")).ok()
    })
    .unwrap_or_default()
}

/// Host, domain, signs, the site it looks like and the clean address, a line each.
#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeLink<'a>(mut env: JNIEnv<'a>, _: JClass<'a>, address: JString<'a>) -> JString<'a> {
    safe(|| {
        let address = string(&mut env, &address)?;
        if address.contains('\n') {
            return None;
        }
        let l = link::look(&address)?;
        env.new_string(format!("{}\n{}\n{}\n{}\n{}", l.host, l.domain, l.signs, l.like, l.clean)).ok()
    })
    .unwrap_or_default()
}

/// "family|weight|italic|cyrillic|latin", or null when the file is not a whole font.
#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeFont<'a>(mut env: JNIEnv<'a>, _: JClass<'a>, path: JString<'a>) -> JString<'a> {
    safe(|| {
        let path = string(&mut env, &path)?;
        if std::fs::metadata(&path).ok()?.len() > 40 << 20 {
            return None;
        }
        let f = font::look(&std::fs::read(&path).ok()?)?;
        env.new_string(format!("{}|{}|{}|{}|{}", f.family, f.weight, f.italic, f.cyrillic, f.latin)).ok()
    })
    .unwrap_or_default()
}

/// One line per measure or time: start, end, amount, unit.
#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeMeasures<'a>(mut env: JNIEnv<'a>, _: JClass<'a>, text: JString<'a>) -> JString<'a> {
    safe(|| {
        let text = string(&mut env, &text)?;
        let lines: Vec<String> = measures::find(&text).iter().map(|f| format!("{} {} {} {}", f.start, f.end, f.amount, f.unit)).collect();
        env.new_string(lines.join("\n")).ok()
    })
    .unwrap_or_default()
}

#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeAnswers<'a>(mut env: JNIEnv<'a>, _: JClass<'a>, question: JString<'a>, texts: JObjectArray<'a>, from: JLongArray<'a>, reply_to: JIntArray<'a>, limit: jint) -> JIntArray<'a> {
    safe(|| {
        let question = string(&mut env, &question)?;
        let texts = strings(&mut env, &texts)?;
        let (mut senders, mut replies) = (vec![0; texts.len()], vec![0; texts.len()]);
        env.get_long_array_region(&from, 0, &mut senders).ok()?;
        env.get_int_array_region(&reply_to, 0, &mut replies).ok()?;
        let messages: Vec<_> = texts.iter().zip(senders).zip(replies).map(|((text, from), reply_to)| answers::Message { text, from, reply_to }).collect();
        let found: Vec<jint> = answers::find(&question, &messages, limit.max(0) as usize).into_iter().map(|i| i as jint).collect();
        ints(&mut env, &found)
    })
    .unwrap_or_default()
}

#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeVoiceCreate(_: JNIEnv, _: JClass, effect: jint, rate: jint) -> jlong {
    safe(|| {
        let effect = voice::Effect::from_id(effect)?;
        let rate = u32::try_from(rate).ok().filter(|r| (8000..=96000).contains(r))?;
        Some(Box::into_raw(Box::new(voice::Changer::new(effect, rate))) as jlong)
    })
    .unwrap_or(0)
}

/// # Safety
/// `handle` comes from `nativeVoiceCreate`, is not freed yet and is used by one thread at a time; the Java wrapper guarantees it.
#[no_mangle]
pub unsafe extern "system" fn Java_org_ngram_core_NgramCore_nativeVoicePush<'a>(mut env: JNIEnv<'a>, _: JClass<'a>, handle: jlong, samples: JShortArray<'a>, count: jint) -> JShortArray<'a> {
    safe(|| {
        let changer = (handle as *mut voice::Changer).as_mut()?;
        let mut input = vec![0i16; usize::try_from(count).ok()?];
        env.get_short_array_region(&samples, 0, &mut input).ok()?;
        let out = changer.push(&input);
        shorts(&mut env, &out)
    })
    .unwrap_or_default()
}

/// Returns the ending and frees the handle.
///
/// # Safety
/// As for `nativeVoicePush`; the handle must not be used afterwards.
#[no_mangle]
pub unsafe extern "system" fn Java_org_ngram_core_NgramCore_nativeVoiceFinish<'a>(mut env: JNIEnv<'a>, _: JClass<'a>, handle: jlong) -> JShortArray<'a> {
    safe(|| {
        if handle == 0 {
            return None;
        }
        let out = Box::from_raw(handle as *mut voice::Changer).finish();
        shorts(&mut env, &out)
    })
    .unwrap_or_default()
}

/// One thing that hears a recording: the first pass over it, the work on it, or the even loudness of the player.
enum Ear {
    Meter(studio::Meter),
    Studio(Box<studio::Studio>),
    Level(studio::Level, usize, usize),
}

fn ear(ear: Ear) -> jlong {
    Box::into_raw(Box::new(ear)) as jlong
}

fn sound(rate: jint, channels: jint) -> Option<(usize, usize)> {
    let rate = usize::try_from(rate).ok().filter(|r| (4000..=192000).contains(r))?;
    Some((rate, usize::try_from(channels).ok().filter(|c| (1..=8).contains(c))?))
}

#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeMeter(_: JNIEnv, _: JClass, rate: jint, channels: jint) -> jlong {
    safe(|| sound(rate, channels).map(|(r, c)| ear(Ear::Meter(studio::Meter::new(r, c))))).unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeLevel(_: JNIEnv, _: JClass, rate: jint, channels: jint) -> jlong {
    safe(|| sound(rate, channels).map(|(r, c)| ear(Ear::Level(studio::Level::new(), r, c)))).unwrap_or(0)
}

/// `wishes`: speed, half tones, bass, treble, room, around, gain.
#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeStudio<'a>(env: JNIEnv<'a>, _: JClass<'a>, rate: jint, channels: jint, rate_to: jint, channels_to: jint, wishes: JFloatArray<'a>) -> jlong {
    safe(|| {
        let ((r, c), (rt, ct)) = (sound(rate, channels)?, sound(rate_to, channels_to)?);
        let mut w = [0f32; 7];
        env.get_float_array_region(&wishes, 0, &mut w).ok()?;
        let wishes = studio::Wishes { speed: w[0], pitch: w[1], bass: w[2], treble: w[3], room: w[4], around: w[5] > 0.5, gain: w[6] };
        Some(ear(Ear::Studio(Box::new(studio::Studio::new(r, c, rt, ct, &wishes)))))
    })
    .unwrap_or(0)
}

/// A meter only listens; the others give the changed sound.
///
/// # Safety
/// `handle` comes from one of the three functions above, is not freed yet and is used by one thread at a time; the Java wrapper guarantees it.
#[no_mangle]
pub unsafe extern "system" fn Java_org_ngram_core_NgramCore_nativePass<'a>(mut env: JNIEnv<'a>, _: JClass<'a>, handle: jlong, samples: JShortArray<'a>, count: jint) -> JShortArray<'a> {
    safe(|| {
        let ear = (handle as *mut Ear).as_mut()?;
        let mut input = vec![0i16; usize::try_from(count).ok()?];
        env.get_short_array_region(&samples, 0, &mut input).ok()?;
        match ear {
            Ear::Meter(m) => {
                m.push(&input);
                None
            }
            Ear::Studio(s) => {
                let out = s.push(&input);
                shorts(&mut env, &out)
            }
            Ear::Level(l, rate, channels) => {
                l.run(&mut input, *rate, *channels);
                shorts(&mut env, &input)
            }
        }
    })
    .unwrap_or_default()
}

/// What a meter has learnt: gain in thousandths, start and end in milliseconds, then `count` heights.
///
/// # Safety
/// As for `nativePass`.
#[no_mangle]
pub unsafe extern "system" fn Java_org_ngram_core_NgramCore_nativeLearnt<'a>(mut env: JNIEnv<'a>, _: JClass<'a>, handle: jlong, count: jint) -> JIntArray<'a> {
    safe(|| {
        let Ear::Meter(m) = (handle as *mut Ear).as_ref()? else { return None };
        let (from, to) = m.bounds();
        let mut out = vec![(m.gain() * 1000.0) as jint, from as jint, to as jint];
        out.extend(m.wave(count.clamp(0, 1000) as usize).into_iter().map(jint::from));
        ints(&mut env, &out)
    })
    .unwrap_or_default()
}

/// Gives the last sound and frees the handle.
///
/// # Safety
/// As for `nativePass`; the handle must not be used afterwards.
#[no_mangle]
pub unsafe extern "system" fn Java_org_ngram_core_NgramCore_nativeLast<'a>(mut env: JNIEnv<'a>, _: JClass<'a>, handle: jlong) -> JShortArray<'a> {
    safe(|| {
        if handle == 0 {
            return None;
        }
        match *Box::from_raw(handle as *mut Ear) {
            Ear::Studio(mut s) => {
                let out = s.finish();
                shorts(&mut env, &out)
            }
            _ => None,
        }
    })
    .unwrap_or_default()
}

/// Writes tags into a copy of the file. `texts`: source, target, title, performer, words.
#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeTag<'a>(mut env: JNIEnv<'a>, _: JClass<'a>, texts: JObjectArray<'a>, cover: JByteArray<'a>) -> jboolean {
    safe(|| {
        let texts = strings(&mut env, &texts)?;
        let [source, target, title, performer, words] = texts.as_slice() else { return None };
        let cover = env.convert_byte_array(&cover).ok()?;
        let file = tags::write(&std::fs::read(source).ok()?, &tags::Tags { title, performer, words, cover: &cover })?;
        std::fs::write(target, file).ok()
    })
    .is_some() as jboolean
}

/// From dislike to liking, see taste.rs.
#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeVerdict(_: JNIEnv, _: JClass, watched: f32, length: f32, usual: f32) -> f32 {
    taste::verdict(watched, length, usual)
}

#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeUsual(_: JNIEnv, _: JClass, before: f32, watched: f32, length: f32) -> f32 {
    taste::usual(before, watched, length)
}

/// What the posts are about: numbers of topics, see topics.rs.
#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeTopics<'a>(mut env: JNIEnv<'a>, _: JClass<'a>, texts: JObjectArray<'a>, titles: JObjectArray<'a>) -> JIntArray<'a> {
    safe(|| {
        let texts = strings(&mut env, &texts)?;
        let titles = strings(&mut env, &titles)?;
        let all: Vec<i32> = texts.iter().zip(&titles).map(|(text, title)| topics::classify(text, title)).collect();
        let out = env.new_int_array(all.len() as i32).ok()?;
        env.set_int_array_region(&out, 0, &all).ok()?;
        Some(out)
    })
    .unwrap_or_default()
}

/// All the topics of the posts: for each of them [topics::MOST_TOPICS] numbers, the main one first, then [topics::NONE]; or [topics::SPAM].
#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeAbout<'a>(mut env: JNIEnv<'a>, _: JClass<'a>, texts: JObjectArray<'a>, titles: JObjectArray<'a>) -> JIntArray<'a> {
    safe(|| {
        let texts = strings(&mut env, &texts)?;
        let titles = strings(&mut env, &titles)?;
        let mut all = Vec::with_capacity(texts.len() * topics::MOST_TOPICS);
        for (text, title) in texts.iter().zip(&titles) {
            let found = topics::about(text, title);
            for i in 0..topics::MOST_TOPICS {
                all.push(match &found { None => topics::SPAM, Some(f) => f.get(i).map_or(topics::NONE, |f| f.0) });
            }
        }
        let out = env.new_int_array(all.len() as i32).ok()?;
        env.set_int_array_region(&out, 0, &all).ok()?;
        Some(out)
    })
    .unwrap_or_default()
}

/// What a channel is about: how sure it is in percent, then pairs of a topic and its share in percent.
#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeChannelTopics<'a>(mut env: JNIEnv<'a>, _: JClass<'a>, title: JString<'a>, description: JString<'a>, posts: JObjectArray<'a>) -> JIntArray<'a> {
    safe(|| {
        let title = string(&mut env, &title)?;
        let description = string(&mut env, &description)?;
        let posts = strings(&mut env, &posts)?;
        let (found, sure) = topics::channel(&title, &description, &posts);
        let mut all = vec![(sure * 100.) as i32];
        for (topic, share) in found { all.extend([topic, (share * 100.).round() as i32]) }
        let out = env.new_int_array(all.len() as i32).ok()?;
        env.set_int_array_region(&out, 0, &all).ok()?;
        Some(out)
    })
    .unwrap_or_default()
}

#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeHeardTopic<'a>(mut env: JNIEnv<'a>, _: JClass<'a>, text: JString<'a>) -> i32 {
    safe(|| Some(topics::by_speech(&string(&mut env, &text)?))).unwrap_or(topics::NONE)
}

/// `kind` gets 1 for music, 2 for somebody speaking, 0 for anything else; returns what is worth recognising.
#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeHear<'a>(env: JNIEnv<'a>, _: JClass<'a>, sound: JFloatArray<'a>, most: jint, kind: JIntArray<'a>) -> JFloatArray<'a> {
    safe(|| {
        let mut pcm = vec![0f32; env.get_array_length(&sound).ok()? as usize];
        env.get_float_array_region(&sound, 0, &mut pcm).ok()?;
        let scene = hearing::listen(&pcm);
        let voices = hearing::voices(&pcm, &scene, usize::try_from(most).ok()?);
        let is = if scene.is_music() { 1 } else if scene.speech_share() > 0. { 2 } else { 0 };
        env.set_int_array_region(&kind, 0, &[is]).ok()?;
        let out = env.new_float_array(voices.len() as i32).ok()?;
        env.set_float_array_region(&out, 0, &voices).ok()?;
        Some(out)
    })
    .unwrap_or_else(|| JFloatArray::from(JObject::null()))
}

#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeSeenTopic<'a>(mut env: JNIEnv<'a>, _: JClass<'a>, names: JObjectArray<'a>, sure: JFloatArray<'a>) -> i32 {
    safe(|| {
        let names = strings(&mut env, &names)?;
        let mut s = vec![0f32; env.get_array_length(&sure).ok()? as usize];
        env.get_float_array_region(&sure, 0, &mut s).ok()?;
        Some(topics::by_picture(&names, &s))
    })
    .unwrap_or(topics::NONE)
}

/// Which topics to ask for, the best first.
#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativePickTopics<'a>(env: JNIEnv<'a>, _: JClass<'a>, scores: JFloatArray<'a>, tries: JFloatArray<'a>, explore: f32, seed: jlong) -> JIntArray<'a> {
    safe(|| {
        let mut s = vec![0f32; env.get_array_length(&scores).ok()? as usize];
        let mut t = vec![0f32; env.get_array_length(&tries).ok()? as usize];
        env.get_float_array_region(&scores, 0, &mut s).ok()?;
        env.get_float_array_region(&tries, 0, &mut t).ok()?;
        let order = taste::pick(&s, &t, explore, seed as u64);
        let out = env.new_int_array(order.len() as i32).ok()?;
        env.set_int_array_region(&out, 0, &order).ok()?;
        Some(out)
    })
    .unwrap_or_default()
}

/// The best order of clips. `weights`: taste, fresh, popular, variety, explore. `topics` are those of the clips and then
/// those of the recent ones.
#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeRankClips<'a>(
    env: JNIEnv<'a>,
    _: JClass<'a>,
    numbers: JFloatArray<'a>,
    channels: JLongArray<'a>,
    topics: JIntArray<'a>,
    weights: JFloatArray<'a>,
    seed: jlong,
    recent: JLongArray<'a>,
) -> JIntArray<'a> {
    safe(|| {
        let mut n = vec![0f32; env.get_array_length(&numbers).ok()? as usize];
        let mut c = vec![0i64; env.get_array_length(&channels).ok()? as usize];
        let mut r = vec![0i64; env.get_array_length(&recent).ok()? as usize];
        let mut w = [0f32; 5];
        let mut t = vec![0i32; env.get_array_length(&topics).ok()? as usize];
        env.get_int_array_region(&topics, 0, &mut t).ok()?;
        env.get_float_array_region(&numbers, 0, &mut n).ok()?;
        env.get_long_array_region(&channels, 0, &mut c).ok()?;
        env.get_long_array_region(&recent, 0, &mut r).ok()?;
        env.get_float_array_region(&weights, 0, &mut w).ok()?;
        let [taste, fresh, popular, variety, explore] = w;
        let order = clips::rank(&n, &c, &t, &clips::Weights { taste, fresh, popular, variety, explore }, seed as u64, &r)?;
        let out = env.new_int_array(order.len() as i32).ok()?;
        env.set_int_array_region(&out, 0, &order).ok()?;
        Some(out)
    })
    .unwrap_or_default()
}

/// Fills the levels of the bands, returns the loudness; negative when the arrays do not suit.
#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeBands<'a>(env: JNIEnv<'a>, _: JClass<'a>, ring: JFloatArray<'a>, start: jint, from: JIntArray<'a>, to: JIntArray<'a>, levels: JFloatArray<'a>) -> f32 {
    safe(|| {
        let count = env.get_array_length(&levels).ok()? as usize;
        if env.get_array_length(&ring).ok()? as usize != sound::WINDOW || count > 64 {
            return None;
        }
        let (mut r, mut a, mut b, mut out) = ([0f32; sound::WINDOW], [0i32; 64], [0i32; 64], [0f32; 64]);
        env.get_float_array_region(&ring, 0, &mut r).ok()?;
        env.get_int_array_region(&from, 0, &mut a[..count]).ok()?;
        env.get_int_array_region(&to, 0, &mut b[..count]).ok()?;
        let rms = sound::bands(&r, start as usize, &a[..count], &b[..count], &mut out[..count])?;
        env.set_float_array_region(&levels, 0, &out[..count]).ok()?;
        Some(rms)
    })
    .unwrap_or(-1.0)
}

#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeAutocorrelation<'a>(env: JNIEnv<'a>, _: JClass<'a>, values: JFloatArray<'a>, count: jint, lags: jint, out: JFloatArray<'a>) -> jboolean {
    safe(|| {
        let mut v = vec![0f32; usize::try_from(count).ok()?];
        let mut o = vec![0f32; usize::try_from(lags).ok()?];
        env.get_float_array_region(&values, 0, &mut v).ok()?;
        if !sound::autocorrelation(&v, &mut o) {
            return None;
        }
        env.set_float_array_region(&out, 0, &o).ok()
    })
    .is_some() as jboolean
}

#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeWaveform<'a>(env: JNIEnv<'a>, _: JClass<'a>, samples: JShortArray<'a>, count: jint) -> jni::objects::JByteArray<'a> {
    safe(|| {
        let mut s = vec![0i16; count.clamp(0, env.get_array_length(&samples).ok()?) as usize];
        env.get_short_array_region(&samples, 0, &mut s).ok()?;
        env.byte_array_from_slice(&sound::waveform(&s)).ok()
    })
    .unwrap_or_default()
}

/// Key, value, key, value… separated by zeros; null when the Python parser has to look.
#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativePluginMetadata<'a>(mut env: JNIEnv<'a>, _: JClass<'a>, path: JString<'a>) -> JString<'a> {
    safe(|| {
        let path = string(&mut env, &path)?;
        let flat: Vec<String> = plugmeta::read(&path)?.into_iter().flat_map(|(k, v)| [k, v]).collect();
        env.new_string(flat.join("\0")).ok()
    })
    .unwrap_or_default()
}

/// False: the bitmap does not suit, the caller uses the old code.
#[cfg(target_os = "android")]
#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeBlur<'a>(env: JNIEnv<'a>, _: JClass<'a>, bitmap: jni::objects::JObject<'a>, radius: jint) -> jboolean {
    safe(|| image::bitmap::with(&env, &bitmap, |picture| image::blur(picture, radius.max(0) as usize))).is_some() as jboolean
}

#[cfg(target_os = "android")]
#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeGradient<'a>(env: JNIEnv<'a>, _: JClass<'a>, bitmap: jni::objects::JObject<'a>, phase: jint, progress: f32, colors: JIntArray<'a>) -> jboolean {
    safe(|| {
        let mut argb = [0; 4];
        env.get_int_array_region(&colors, 0, &mut argb).ok()?;
        image::bitmap::with(&env, &bitmap, |picture| image::gradient(picture, phase.rem_euclid(8) as usize, progress, argb.map(|c| c as u32)))
    })
    .is_some() as jboolean
}

/// The operations of `pixels`. False or a negative number: the bitmap does not suit, the caller uses the old code.
#[cfg(target_os = "android")]
mod bitmaps {
    use super::*;
    use crate::image::bitmap::{layer, pair};
    use crate::pixels::{self, Backdrop, Format};
    use jni::objects::{JByteBuffer, JObject};
    use jni::sys::{jfloat, JNI_FALSE, JNI_TRUE};

    fn flag(done: Option<()>) -> jboolean {
        done.is_some() as jboolean
    }

    #[no_mangle]
    pub extern "system" fn Java_org_ngram_core_NgramCore_nativeQuickBlur<'a>(env: JNIEnv<'a>, _: JClass<'a>, bitmap: JObject<'a>, radius: jint) -> jboolean {
        flag(safe(|| {
            layer(&env, &bitmap, |l| {
                pixels::quick_blur(l, radius);
                Some(())
            })
        }))
    }

    #[no_mangle]
    pub extern "system" fn Java_org_ngram_core_NgramCore_nativeNeedsInvert<'a>(env: JNIEnv<'a>, _: JClass<'a>, bitmap: JObject<'a>) -> jint {
        safe(|| layer(&env, &bitmap, |l| Some(pixels::needs_invert(l) as jint))).unwrap_or(-1)
    }

    #[no_mangle]
    pub extern "system" fn Java_org_ngram_core_NgramCore_nativeDither<'a>(env: JNIEnv<'a>, _: JClass<'a>, bitmap: JObject<'a>, colors: JIntArray<'a>, x0: jint, y0: jint, x1: jint, y1: jint) -> jboolean {
        flag(safe(|| {
            let mut c = [0; 2];
            env.get_int_array_region(&colors, 0, &mut c).ok()?;
            layer(&env, &bitmap, |l| pixels::dithered_gradient(l, c.map(|c| c as u32), (x0, y0), (x1, y1), pixels::seed()))
        }))
    }

    #[no_mangle]
    pub extern "system" fn Java_org_ngram_core_NgramCore_nativeCopy<'a>(env: JNIEnv<'a>, _: JClass<'a>, from: JObject<'a>, to: JObject<'a>) -> jboolean {
        flag(safe(|| pair(&env, &from, &to, pixels::copy)))
    }

    #[no_mangle]
    pub extern "system" fn Java_org_ngram_core_NgramCore_nativeExtractAlpha<'a>(env: JNIEnv<'a>, _: JClass<'a>, from: JObject<'a>, to: JObject<'a>) -> jboolean {
        flag(safe(|| pair(&env, &from, &to, pixels::extract_alpha)))
    }

    #[no_mangle]
    pub extern "system" fn Java_org_ngram_core_NgramCore_nativeAlphaInvert<'a>(env: JNIEnv<'a>, _: JClass<'a>, from: JObject<'a>, to: JObject<'a>, intensity: jint) -> jboolean {
        flag(safe(|| pair(&env, &from, &to, |a, b| pixels::alpha_invert(a, b, intensity))))
    }

    #[no_mangle]
    pub extern "system" fn Java_org_ngram_core_NgramCore_nativeMultiply<'a>(env: JNIEnv<'a>, _: JClass<'a>, from: JObject<'a>, to: JObject<'a>, factor: jfloat) -> jboolean {
        flag(safe(|| pair(&env, &from, &to, |a, b| pixels::multiply(a, b, factor))))
    }

    #[no_mangle]
    pub extern "system" fn Java_org_ngram_core_NgramCore_nativeSoftLight<'a>(env: JNIEnv<'a>, _: JClass<'a>, from: JObject<'a>, to: JObject<'a>, color: jint) -> jboolean {
        flag(safe(|| pair(&env, &from, &to, |a, b| pixels::soft_light(a, b, color as u32))))
    }

    /// The colour, or -1 above 32 bits when the bitmap does not suit.
    #[no_mangle]
    pub extern "system" fn Java_org_ngram_core_NgramCore_nativeAverage<'a>(env: JNIEnv<'a>, _: JClass<'a>, bitmap: JObject<'a>, left: jint, top: jint, right: jint, bottom: jint) -> jlong {
        safe(|| layer(&env, &bitmap, |l| Some(pixels::average(l, left, top, right, bottom) as jlong))).unwrap_or(-1)
    }

    #[no_mangle]
    pub extern "system" fn Java_org_ngram_core_NgramCore_nativeReplyLine<'a>(env: JNIEnv<'a>, _: JClass<'a>, bitmap: JObject<'a>, first: jint, second: jint, third: jint, bar: jint, has_third: jboolean) -> jboolean {
        flag(safe(|| layer(&env, &bitmap, |l| pixels::reply_line(l, [first, second, third].map(|c| c as u32), bar, has_third != 0))))
    }

    #[no_mangle]
    pub extern "system" fn Java_org_ngram_core_NgramCore_nativeQrBackdrop<'a>(
        env: JNIEnv<'a>,
        _: JClass<'a>,
        bitmap: JObject<'a>,
        ring: JObject<'a>,
        cell: jfloat,
        count: jint,
        shapes: JFloatArray<'a>,
        colors: JIntArray<'a>,
        wave: JFloatArray<'a>,
    ) -> jboolean {
        flag(safe(|| {
            if count < 1 || env.is_same_object(&bitmap, &ring).ok()? {
                return None;
            }
            let waving = count > 1 && !wave.is_null();
            let (mut s, mut c, mut w) = ([0f32; 14], [0; 7], [0f32; 15]);
            let (s, c) = (&mut s[..if waving { 14 } else { 7 }], &mut c[..if waving { 7 } else { 3 }]);
            env.get_float_array_region(&shapes, 0, s).ok()?;
            env.get_int_array_region(&colors, 0, c).ok()?;
            if waving {
                env.get_float_array_region(&wave, 0, &mut w).ok()?;
            }
            let numbers = Backdrop { cell, shapes: s, colors: c, wave: waving.then_some(&w) };
            layer(&env, &bitmap, |back| {
                let size = (back.width, back.height);
                let mut done = false;
                if waving {
                    layer(&env, &ring, |ring| {
                        if ring.format == Format::Rgba8888 && (ring.width, ring.height) == size {
                            done = pixels::qr_backdrop(back, Some(ring), &numbers).is_some();
                        }
                        Some(())
                    });
                }
                if done {
                    Some(())
                } else {
                    pixels::qr_backdrop(back, None, &numbers)
                }
            })
        }))
    }

    /// # Safety
    /// The Java side does not change the buffers during the call.
    #[no_mangle]
    pub unsafe extern "system" fn Java_org_ngram_core_NgramCore_nativeEnhance<'a>(env: JNIEnv<'a>, _: JClass<'a>, hsv: JByteBuffer<'a>, width: jint, height: jint, out: JByteBuffer<'a>) -> jboolean {
        let done = safe(|| {
            if env.is_same_object(&hsv, &out).ok()? {
                return None;
            }
            let bytes = |b: &JByteBuffer| Some((env.get_direct_buffer_address(b).ok()?, env.get_direct_buffer_capacity(b).ok()?));
            let ((hsv, hsv_len), (out, out_len)) = (bytes(&hsv)?, bytes(&out)?);
            let (hsv, out) = (std::slice::from_raw_parts(hsv, hsv_len), std::slice::from_raw_parts_mut(out, out_len));
            pixels::enhance_curves(hsv, usize::try_from(width).ok()?, usize::try_from(height).ok()?, out)
        });
        if done.is_some() { JNI_TRUE } else { JNI_FALSE }
    }
}

/// The picture is changed in place; false when nothing was done.
#[no_mangle]
pub extern "system" fn Java_org_ngram_core_NgramCore_nativeFx<'a>(env: JNIEnv<'a>, _: JClass<'a>, pixels: JIntArray<'a>, w: jint, h: jint, kind: jint, strength: jfloat, seed: jint) -> jboolean {
    safe(|| {
        let mut own = vec![0i32; env.get_array_length(&pixels).ok()? as usize];
        env.get_int_array_region(&pixels, 0, &mut own).ok()?;
        // SAFETY: the two whole-number types have the same size and any value fits either of them
        let dots = unsafe { std::slice::from_raw_parts_mut(own.as_mut_ptr() as *mut u32, own.len()) };
        if !fx::apply(dots, usize::try_from(w).ok()?, usize::try_from(h).ok()?, kind, strength, seed as u32) {
            return None;
        }
        env.set_int_array_region(&pixels, 0, &own).ok()
    })
    .is_some() as jboolean
}
