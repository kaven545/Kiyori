use jni::JNIEnv;
use jni::objects::{JClass, JString};
use jni::sys::jstring;
use kiyori_core::anima::{AnimaTokenizer, tokens_json};

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_kiyori_platform_anima_AnimaTokenizerBridge_nativeTokenize(
    mut env: JNIEnv,
    _class: JClass,
    qwen: JString,
    t5: JString,
    prompt: JString,
) -> jstring {
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(
        || -> Result<String, String> {
            let read = |env: &mut JNIEnv, value: &JString, maximum| {
                super::read_string(env, value, maximum)
                    .map_err(|_| "ANIMA_JNI_INVALID_STRING".to_owned())
            };
            let qwen = read(&mut env, &qwen, 16 * 1024 * 1024)?;
            let t5 = read(&mut env, &t5, 8 * 1024 * 1024)?;
            let prompt = read(&mut env, &prompt, 16 * 1024)?;
            let tokenizer = AnimaTokenizer::from_json(&qwen, &t5).map_err(str::to_owned)?;
            let tokens = tokenizer.encode(&prompt).map_err(str::to_owned)?;
            Ok(tokens_json(&tokens))
        },
    ));
    match result {
        Ok(Ok(output)) => env
            .new_string(output)
            .map(|value| value.into_raw())
            .unwrap_or(std::ptr::null_mut()),
        failure => {
            // 保留 JNI 已有 OOM/非法字符串异常；不记录 prompt 或模型 JSON。
            if !env.exception_check().unwrap_or(true) {
                let error = match failure {
                    Ok(Err(error)) => error,
                    Err(_) => "ANIMA_JNI_PANIC".to_owned(),
                    Ok(Ok(_)) => unreachable!(),
                };
                let _ = env.throw_new("java/lang/IllegalStateException", error);
            }
            std::ptr::null_mut()
        }
    }
}
