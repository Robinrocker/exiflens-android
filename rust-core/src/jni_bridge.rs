use crate::exif_engine::*;
use jni::{
    objects::{JByteArray, JObject, JString},
    sys::{jboolean, jbyteArray, jstring},
    JNIEnv,
};
use std::panic::{catch_unwind, AssertUnwindSafe};

fn string_result(env: &JNIEnv, output: String) -> jstring {
    env.new_string(output)
        .map(JString::into_raw)
        .unwrap_or_default()
}

#[no_mangle]
pub extern "system" fn Java_local_exiflens_nativebridge_ExifLensNative_parseExifBytes(
    env: JNIEnv,
    _this: JObject,
    data: JByteArray,
) -> jstring {
    catch_unwind(AssertUnwindSafe(|| {
        let bytes = env.convert_byte_array(data).unwrap_or_default();
        string_result(&env, parse_exif_bytes(&bytes))
    }))
    .unwrap_or_else(|_| string_result(&env, parse_exif_bytes(&[])))
}

#[no_mangle]
pub extern "system" fn Java_local_exiflens_nativebridge_ExifLensNative_stripJpegMetadata(
    env: JNIEnv,
    _this: JObject,
    data: JByteArray,
    keep: jboolean,
) -> jbyteArray {
    let bytes = catch_unwind(AssertUnwindSafe(|| {
        let bytes = env.convert_byte_array(data).unwrap_or_default();
        strip_jpeg_metadata(&bytes, keep != 0)
    }))
    .unwrap_or_default();
    env.byte_array_from_slice(&bytes)
        .map(JByteArray::into_raw)
        .unwrap_or_default()
}

#[no_mangle]
pub extern "system" fn Java_local_exiflens_nativebridge_ExifLensNative_aggregateStats(
    mut env: JNIEnv,
    _this: JObject,
    input: JString,
) -> jstring {
    let result = catch_unwind(AssertUnwindSafe(|| {
        let s: String = env.get_string(&input).map(Into::into).unwrap_or_default();
        aggregate_stats(&s)
    }))
    .unwrap_or_else(|_| aggregate_stats("[]"));
    string_result(&env, result)
}
