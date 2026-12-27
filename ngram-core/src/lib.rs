//! Native side of `org.ngram.core.NgramCore`. A failure never crosses into Java as a crash: every call falls back to an empty result.

pub mod answers;
pub mod ban;
pub mod clips;
pub mod guess;
pub mod hearing;
pub mod image;
pub mod money;
pub mod pixels;
pub mod plugmeta;
pub mod sound;
pub mod taste;
pub mod topics;
pub mod voice;
pub mod words;

use jni::objects::{JClass, JFloatArray, JIntArray, JLongArray, JObject, JObjectArray, JShortArray, JString};
use jni::sys::{jboolean, jint, jlong};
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
