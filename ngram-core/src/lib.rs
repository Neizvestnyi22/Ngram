//! Native side of `org.ngram.core.NgramCore`. A failure never crosses into Java as a crash: every call falls back to an empty result.

pub mod answers;
pub mod ban;
pub mod image;
pub mod money;
pub mod voice;
pub mod words;

use jni::objects::{JClass, JIntArray, JLongArray, JObjectArray, JShortArray, JString};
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
