//! Android 真实请求复用共享协议核心；此薄适配不读取配置、密钥，不创建网络或数据库。
use jni::JNIEnv;
use jni::objects::{JClass, JString};
use jni::sys::{JNI_FALSE, jboolean, jint, jstring};
use kiyori_core::assistant::responses_execution::{
    ResumeAction, SubmissionAction, classify_resume, classify_submission,
};
use kiyori_core::assistant::responses_request::compile_request;
use serde_json::{Value, json};

mod anima;
mod committed;

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_kiyori_platform_ai_KiyoriResponsesCore_projectUsage(
    mut env: JNIEnv,
    _class: JClass,
    source: JString,
) -> jstring {
    run_json(&mut env, source, |source| {
        kiyori_core::assistant::usage::project_usage_json(source).map_err(str::to_owned)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_kiyori_platform_ai_KiyoriResponsesCore_observeUsage(
    mut env: JNIEnv,
    _class: JClass,
    previous: JString,
    update: JString,
) -> jstring {
    run_operation(&mut env, |env| {
        let previous = read_string(env, &previous, 16 * 1024 * 1024)?;
        let update = read_string(env, &update, 16 * 1024 * 1024)?;
        if previous.len() > 16 * 1024 * 1024 || update.len() > 16 * 1024 * 1024 {
            return Err("RESPONSES_REQUEST_LIMIT".into());
        }
        kiyori_core::assistant::usage::observe_usage_json(&previous, &update).map_err(str::to_owned)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_kiyori_platform_memory_KiyoriMemoryCore_planDocument(
    mut env: JNIEnv,
    _class: JClass,
    source: JString,
) -> jstring {
    run_json(&mut env, source, |source| {
        kiyori_core::memory::plan_document_json(source).map_err(str::to_owned)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_kiyori_platform_memory_KiyoriMemoryCore_projectGraph(
    mut env: JNIEnv,
    _class: JClass,
    source: JString,
) -> jstring {
    run_json(&mut env, source, |source| {
        kiyori_core::memory::graph_projection_json(source).map_err(str::to_owned)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_kiyori_platform_ai_KiyoriResponsesCore_classifyCancellationReceipt(
    mut env: JNIEnv,
    _class: JClass,
    source: JString,
) -> jstring {
    run_json(&mut env, source, |source| {
        let input: Value =
            serde_json::from_str(source).map_err(|_| "RESPONSES_CANCEL_INVALID_RECEIPT")?;
        let confirmed = kiyori_core::assistant::responses_execution::cancellation_confirmed(
            input["responseId"]
                .as_str()
                .ok_or("RESPONSES_CANCEL_INVALID_RECEIPT")?,
            input["receipt"]
                .as_str()
                .ok_or("RESPONSES_CANCEL_INVALID_RECEIPT")?,
        )
        .map_err(|_| "RESPONSES_CANCEL_INVALID_RECEIPT")?;
        Ok(json!({"confirmed":confirmed}).to_string())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_kiyori_platform_ai_KiyoriResponsesCore_coordinateToolInvocation(
    mut env: JNIEnv,
    _class: JClass,
    source: JString,
) -> jstring {
    run_json(&mut env, source, |source| {
        kiyori_core::assistant::tool_invocation::coordinate_json(source)
            .map_err(|error| error.to_string())
    })
}

/// Java UTF-16 与 modified UTF-8 严格转换，不把无效代理项替换后发送到供应商。
/// panic 与协议失败都止于 JNI 边界；绝不返回部分请求或退回另一套编译器。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_kiyori_platform_ai_KiyoriResponsesCore_compileRequest(
    mut env: JNIEnv,
    _class: JClass,
    source: JString,
    plain_reasoning_replay: jboolean,
) -> jstring {
    run_json(&mut env, source, |source| {
        compile_request(source, plain_reasoning_replay != JNI_FALSE)
            .map_err(|error| error.to_string())
    })
}

/// 实际 Android 请求走同一完整编译链；两个字符串均在复制前检查上限。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_kiyori_platform_ai_KiyoriResponsesCore_compileModelRequest(
    mut env: JNIEnv,
    _class: JClass,
    source: JString,
    configuration: JString,
) -> jstring {
    run_operation(&mut env, |env| {
        use kiyori_core::assistant::request_compiler::{self, RequestConfiguration};
        let source = read_string(env, &source, 16 * 1024 * 1024)?;
        let configuration = read_string(env, &configuration, 64 * 1024)?;
        let config = RequestConfiguration::from_json(&configuration).map_err(|e| e.to_string())?;
        request_compiler::compile(&source, config)
            .map(|result| result.request_json)
            .map_err(|e| e.to_string())
    })
}

fn run_json(
    env: &mut JNIEnv,
    source: JString,
    operation: impl FnOnce(&str) -> Result<String, String>,
) -> jstring {
    run_operation(env, |env| operation(&read_json(env, &source)?))
}

fn read_json(env: &mut JNIEnv, source: &JString) -> Result<String, String> {
    let source = read_string(env, source, 16 * 1024 * 1024)?;
    if source.len() > 16 * 1024 * 1024 {
        return Err("RESPONSES_REQUEST_LIMIT".into());
    }
    Ok(source)
}

fn write_json(env: &mut JNIEnv, json: String) -> Result<jstring, String> {
    if json.len() > 16 * 1024 * 1024 {
        return Err("RESPONSES_REQUEST_LIMIT".into());
    }
    env.new_string(json)
        .map(|value| value.into_raw())
        .map_err(|_| "RESPONSES_JNI_INVALID_STRING".into())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_kiyori_platform_ai_KiyoriResponsesCore_resolveModelProfile(
    mut env: JNIEnv,
    _class: JClass,
    source: JString,
) -> jstring {
    run_operation(&mut env, |env| {
        let source = read_string(env, &source, 64 * 1024)?;
        kiyori_core::assistant::model_profile::resolve_responses_json(&source)
            .map_err(str::to_owned)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_kiyori_platform_ai_KiyoriResponsesCore_applyRequestFeatures(
    mut env: JNIEnv,
    _class: JClass,
    source: JString,
) -> jstring {
    run_json(&mut env, source, |source| {
        kiyori_core::assistant::responses_features::apply_json(source)
            .map_err(|error| error.to_string())
    })
}

fn run_operation(
    env: &mut JNIEnv,
    operation: impl FnOnce(&mut JNIEnv) -> Result<String, String>,
) -> jstring {
    jni_call(env, |env| {
        let json = operation(env)?;
        write_json(env, json)
    })
}

fn jni_call<T: Default>(
    env: &mut JNIEnv,
    action: impl FnOnce(&mut JNIEnv) -> Result<T, String>,
) -> T {
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| action(env)));
    match result {
        Ok(Ok(value)) => value,
        result => {
            // JNI 自身已有 pending exception 时保留它，避免覆盖 OOM/非法参数。
            if !env.exception_check().unwrap_or(true) {
                let message = match result {
                    Ok(Err(error)) => error,
                    Err(_) => "RESPONSES_JNI_PANIC".into(),
                    Ok(Ok(_)) => unreachable!(),
                };
                let _ = env.throw_new("java/lang/IllegalStateException", message);
            }
            T::default()
        }
    }
}

fn read_string(env: &mut JNIEnv, source: &JString, max_units: i32) -> Result<String, String> {
    if source.is_null() {
        return Err("RESPONSES_JNI_INVALID_STRING".into());
    }
    // UTF-16 code units 是 UTF-8 字节数的下界；使用 JNI 原生 GetStringLength（无反射、无局部引用）
    // 在复制整个请求前先拒绝超限输入。
    let raw_env = env.get_raw();
    // SAFETY: source 已判非空且为有效 JString，raw_env 为当前线程有效 JNIEnv*。
    let length = unsafe {
        let get_len = (**raw_env)
            .GetStringLength
            .ok_or("RESPONSES_JNI_INVALID_STRING")?;
        get_len(raw_env, source.as_raw())
    };
    if length < 0 {
        return Err("RESPONSES_JNI_INVALID_STRING".into());
    }
    if length > max_units {
        return Err("RESPONSES_REQUEST_LIMIT".into());
    }
    let java = env
        .get_string(source)
        .map_err(|_| "RESPONSES_JNI_INVALID_STRING")?;
    // jni 0.21 的 String::from(JavaStr) 在 CESU-8 解码失败时会 lossy 替换；协议正文和
    // 执行身份都不允许这种静默变化。复用 jni 已锁定的 cesu8，显式拒绝孤立 UTF-16 代理项。
    cesu8::from_java_cesu8(java.to_bytes())
        .map(|value| value.into_owned())
        .map_err(|_| "RESPONSES_JNI_INVALID_STRING".into())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_kiyori_platform_ai_KiyoriResponsesCore_compileToolDiscovery(
    mut env: JNIEnv,
    _class: JClass,
    source: JString,
    enabled: jboolean,
) -> jstring {
    run_json(&mut env, source, |source| {
        let tools: Value =
            serde_json::from_str(source).map_err(|_| "RESPONSES_REQUEST_INVALID_FIELD")?;
        let tools = tools.as_array().ok_or("RESPONSES_REQUEST_INVALID_FIELD")?;
        let result = kiyori_core::assistant::tool_discovery::compile(tools, enabled != JNI_FALSE)
            .map_err(|error| error.to_string())?;
        Ok(json!({
            "tools": result.tools,
            "deferredFunctionCount": result.deferred_function_count,
            "toolSearchAdded": result.tool_search_added,
        })
        .to_string())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_kiyori_platform_ai_KiyoriResponsesCore_compilePromptCacheKey(
    mut env: JNIEnv,
    _class: JClass,
    source: JString,
) -> jstring {
    run_json(&mut env, source, |source| {
        let input: Value =
            serde_json::from_str(source).map_err(|_| "RESPONSES_REQUEST_INVALID_FIELD")?;
        let messages = input["messages"]
            .as_array()
            .ok_or("RESPONSES_REQUEST_INVALID_FIELD")?;
        let namespace = input["namespace"]
            .as_str()
            .ok_or("RESPONSES_REQUEST_INVALID_FIELD")?;
        let model = input["model"]
            .as_str()
            .ok_or("RESPONSES_REQUEST_INVALID_FIELD")?;
        let tool_call = input["toolCall"]
            .as_bool()
            .ok_or("RESPONSES_REQUEST_INVALID_FIELD")?;
        let tools = input.get("tools").filter(|value| !value.is_null());
        let session_key = match input.get("sessionKey") {
            None | Some(Value::Null) => None,
            Some(Value::String(value)) => Some(value.as_str()),
            _ => return Err("RESPONSES_REQUEST_INVALID_FIELD".into()),
        };
        let key = kiyori_core::assistant::prompt_cache::key_with_session(
            messages,
            tools,
            namespace,
            model,
            tool_call,
            session_key,
        )
        .map_err(|error| error.to_string())?;
        Ok(json!({"key": key}).to_string())
    })
}

/// 固定 wire 编码：0=失败，1=允许原策略重试，2=POST unknown / GET 过期。
/// 决策不执行重试；宿主仍持有 body 提交阶段、代理、退避与取消。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_kiyori_platform_ai_KiyoriResponsesCore_classifyHttpFailure(
    _env: JNIEnv,
    _class: JClass,
    status: jint,
    resume: jboolean,
) -> jint {
    let Ok(status) = u16::try_from(status) else {
        return 0;
    };
    if resume != JNI_FALSE {
        match classify_resume(status) {
            ResumeAction::Fail => 0,
            ResumeAction::RetrySameResponse => 1,
            ResumeAction::Expire => 2,
        }
    } else {
        match classify_submission(status) {
            SubmissionAction::Fail => 0,
            SubmissionAction::RetryExplicitRejection => 1,
            SubmissionAction::SubmissionUnknown => 2,
        }
    }
}
