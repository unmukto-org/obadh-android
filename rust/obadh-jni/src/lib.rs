//! JNI shim over the Obadh engine's C ABI (v4, `include/obadh.h` in obadh_engine).
//!
//! UTF-8 buffers and packed little-endian records cross the boundary, nothing else. Handles are
//! opaque `jlong`s. Packed records are returned as raw `byte[]` and decoded in Kotlin
//! (`PackedRecords`). Status codes, where a call reports one, are written to `status[0]` of an
//! optional `int[]`. No thread safety here: the Kotlin side serializes what the ABI requires
//! (a session and the personal store it borrows run one call at a time).

use std::ptr;

use jni::objects::{JByteArray, JClass, JIntArray};
use jni::sys::{jboolean, jbyteArray, jint, jlong, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use obadh_engine::cabi;

/// Large enough for every result on the typing path (a full `rank` with its gate section is a
/// few KiB at most), so a call never runs twice: a second call would compute the answer again.
const SCRATCH: usize = 8192;

/// snprintf-style writers return the bytes they need and copy only when the buffer fits: one
/// crossing in the common case, one retry for a larger result (an exported personal store).
fn read_bytes(mut write: impl FnMut(*mut u8, usize) -> usize) -> Vec<u8> {
    let mut scratch = [0u8; SCRATCH];
    let required = write(scratch.as_mut_ptr(), SCRATCH);
    if required <= SCRATCH {
        return scratch[..required].to_vec();
    }
    let mut large = vec![0u8; required];
    if write(large.as_mut_ptr(), required) != required {
        return Vec::new();
    }
    large
}

fn input(env: &JNIEnv, arr: &JByteArray) -> Vec<u8> {
    if arr.is_null() {
        return Vec::new();
    }
    env.convert_byte_array(arr).unwrap_or_default()
}

fn out(env: &JNIEnv, bytes: Vec<u8>) -> jbyteArray {
    env.byte_array_from_slice(&bytes)
        .map(|a| a.into_raw())
        .unwrap_or(ptr::null_mut())
}

/// Write `values` to the start of an optional `int[]`.
fn report(env: &mut JNIEnv, target: &JIntArray, values: &[u32]) {
    if target.is_null() {
        return;
    }
    let ints: Vec<jint> = values.iter().map(|&v| v as jint).collect();
    let length = env.get_array_length(target).unwrap_or(0).max(0) as usize;
    let count = ints.len().min(length);
    let _ = env.set_int_array_region(target, 0, &ints[..count]);
}

// ---------------------------------------------------------------- version

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_abiVersion(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    cabi::obadh_abi_version() as jint
}

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_engineVersion(
    env: JNIEnv,
    _class: JClass,
) -> jbyteArray {
    let bytes = read_bytes(|o, c| unsafe { cabi::obadh_engine_version(o, c) });
    out(&env, bytes)
}

// ------------------------------------------------------------- sessionless

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_transliterateKeys(
    env: JNIEnv,
    _class: JClass,
    keys: JByteArray,
) -> jbyteArray {
    let keys = input(&env, &keys);
    let bytes = read_bytes(|o, c| unsafe {
        cabi::obadh_transliterate_keys(keys.as_ptr(), keys.len(), o, c, ptr::null_mut())
    });
    out(&env, bytes)
}

/// The deterministic engine, for keys past the preedit bound that `transliterateKeys` refuses.
/// One per process: the Kotlin side never frees it.
#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_engineNew(
    _env: JNIEnv,
    _class: JClass,
) -> jlong {
    cabi::obadh_engine_new() as jlong
}

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_transliterate(
    env: JNIEnv,
    _class: JClass,
    engine: jlong,
    roman: JByteArray,
) -> jbyteArray {
    let roman = input(&env, &roman);
    let bytes = read_bytes(|o, c| unsafe {
        cabi::obadh_transliterate(engine as *const _, roman.as_ptr(), roman.len(), o, c)
    });
    out(&env, bytes)
}

// ------------------------------------------------------------------- model

/// `result` receives `[status, parts]`.
#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_modelOpen(
    mut env: JNIEnv,
    _class: JClass,
    directory: JByteArray,
    result: JIntArray,
) -> jlong {
    let directory = input(&env, &directory);
    let mut status = 0u32;
    let mut parts = 0u32;
    let handle = unsafe {
        cabi::obadh_model_open(directory.as_ptr(), directory.len(), &mut status, &mut parts)
    };
    report(&mut env, &result, &[status, parts]);
    handle as jlong
}

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_modelFree(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle != 0 {
        unsafe { cabi::obadh_model_free(handle as *mut _) }
    }
}

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_modelFingerprint(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jlong {
    unsafe { cabi::obadh_model_fingerprint(handle as *const _) as jlong }
}

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_modelPartStatus(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    part: jint,
) -> jint {
    unsafe { cabi::obadh_model_part_status(handle as *const _, part as u32) as jint }
}

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_modelDetailed(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
    keys: JByteArray,
    limit: jint,
) -> jbyteArray {
    let keys = input(&env, &keys);
    let bytes = read_bytes(|o, c| unsafe {
        cabi::obadh_model_detailed(
            handle as *const _,
            keys.as_ptr(),
            keys.len(),
            limit.max(0) as u32,
            o,
            c,
            ptr::null_mut(),
        )
    });
    out(&env, bytes)
}

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_modelAlternatives(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
    word: JByteArray,
    limit: jint,
) -> jbyteArray {
    let word = input(&env, &word);
    let bytes = read_bytes(|o, c| unsafe {
        cabi::obadh_model_alternatives(
            handle as *const _,
            word.as_ptr(),
            word.len(),
            limit.max(0) as u32,
            o,
            c,
        )
    });
    out(&env, bytes)
}

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_modelFrequency(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
    word: JByteArray,
) -> jlong {
    let word = input(&env, &word);
    unsafe { cabi::obadh_model_frequency(handle as *const _, word.as_ptr(), word.len()) as jlong }
}

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_modelWordEmoji(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
    text: JByteArray,
) -> jbyteArray {
    let text = input(&env, &text);
    let bytes = read_bytes(|o, c| unsafe {
        cabi::obadh_model_word_emoji(
            handle as *const _,
            text.as_ptr(),
            text.len(),
            o,
            c,
            ptr::null_mut(),
        )
    });
    out(&env, bytes)
}

// ---------------------------------------------------------------- personal

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_personalNew(
    _env: JNIEnv,
    _class: JClass,
) -> jlong {
    cabi::obadh_personal_new() as jlong
}

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_personalFree(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle != 0 {
        unsafe { cabi::obadh_personal_free(handle as *mut _) }
    }
}

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_personalImport(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
    bytes: JByteArray,
    marker: jlong,
    now: jlong,
) -> jint {
    let bytes = input(&env, &bytes);
    unsafe {
        cabi::obadh_personal_import(
            handle as *mut _,
            bytes.as_ptr(),
            bytes.len(),
            marker as u64,
            now as u64,
        ) as jint
    }
}

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_personalExport(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jbyteArray {
    let bytes = read_bytes(|o, c| unsafe { cabi::obadh_personal_export(handle as *const _, o, c) });
    out(&env, bytes)
}

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_personalGeneration(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jlong {
    unsafe { cabi::obadh_personal_generation(handle as *const _) as jlong }
}

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_personalClear(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    generation: jlong,
) {
    unsafe { cabi::obadh_personal_clear(handle as *mut _, generation as u64) }
}

#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_personalLearn(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    model: jlong,
    committed: JByteArray,
    word: JByteArray,
    event: jint,
    now: jlong,
    status: JIntArray,
) -> jlong {
    let committed = input(&env, &committed);
    let word = input(&env, &word);
    let mut code = 0u32;
    let receipt = unsafe {
        cabi::obadh_personal_learn(
            handle as *mut _,
            model as *const _,
            committed.as_ptr(),
            committed.len(),
            word.as_ptr(),
            word.len(),
            event as u32,
            now as u64,
            &mut code,
        )
    };
    report(&mut env, &status, &[code]);
    receipt as jlong
}

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_personalUnlearn(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    receipt: jlong,
) -> jint {
    unsafe { cabi::obadh_personal_unlearn(handle as *mut _, receipt as u64) as jint }
}

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_personalIsProtected(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
    word: JByteArray,
    now: jlong,
) -> jboolean {
    let word = input(&env, &word);
    let protected = unsafe {
        cabi::obadh_personal_is_protected(handle as *const _, word.as_ptr(), word.len(), now as u64)
    };
    if protected == 1 {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

// ----------------------------------------------------------------- session

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_sessionNew(
    _env: JNIEnv,
    _class: JClass,
    model: jlong,
    personal: jlong,
) -> jlong {
    unsafe { cabi::obadh_session_new(model as *const _, personal as *mut _) as jlong }
}

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_sessionFree(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle != 0 {
        unsafe { cabi::obadh_session_free(handle as *mut _) }
    }
}

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_sessionSync(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
    committed: JByteArray,
) -> jint {
    let committed = input(&env, &committed);
    unsafe {
        cabi::obadh_session_sync(handle as *mut _, committed.as_ptr(), committed.len()) as jint
    }
}

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_sessionSuggest(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    committed: JByteArray,
    limit: jint,
    now: jlong,
    status: JIntArray,
) -> jbyteArray {
    let committed = input(&env, &committed);
    let mut code = 0u32;
    let bytes = read_bytes(|o, c| unsafe {
        cabi::obadh_session_suggest(
            handle as *mut _,
            committed.as_ptr(),
            committed.len(),
            ptr::null(),
            0,
            limit.max(0) as u32,
            now as u64,
            o,
            c,
            &mut code,
        )
    });
    report(&mut env, &status, &[code]);
    out(&env, bytes)
}

#[no_mangle]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_sessionScore(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    committed: JByteArray,
    words: JByteArray,
    status: JIntArray,
) -> jbyteArray {
    let committed = input(&env, &committed);
    let words = input(&env, &words);
    let mut code = 0u32;
    let bytes = read_bytes(|o, c| unsafe {
        cabi::obadh_session_score(
            handle as *mut _,
            committed.as_ptr(),
            committed.len(),
            words.as_ptr(),
            words.len(),
            o,
            c,
            &mut code,
        )
    });
    report(&mut env, &status, &[code]);
    out(&env, bytes)
}

#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_org_unmukto_obadh_engine_ObadhNative_sessionRank(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    committed: JByteArray,
    keys: JByteArray,
    now: jlong,
    mode: jint,
    gate_limit: jint,
    status: JIntArray,
) -> jbyteArray {
    let committed = input(&env, &committed);
    let keys = input(&env, &keys);
    let mut code = 0u32;
    let bytes = read_bytes(|o, c| unsafe {
        cabi::obadh_session_rank(
            handle as *mut _,
            committed.as_ptr(),
            committed.len(),
            keys.as_ptr(),
            keys.len(),
            now as u64,
            mode as u32,
            gate_limit.max(0) as u32,
            o,
            c,
            &mut code,
        )
    });
    report(&mut env, &status, &[code]);
    out(&env, bytes)
}
