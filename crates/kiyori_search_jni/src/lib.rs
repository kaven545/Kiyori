//! Android 文件工具的 JNI 适配；搜索只由共享 kiyori_search 实现。
use jni::JNIEnv;
use jni::objects::{JClass, JObjectArray, JString};
use jni::sys::{JNI_FALSE, jboolean, jint, jlong, jstring};
use kiyori_search::{SearchCancellation, SearchRequest, search_with_cancellation};
use serde::Serialize;
use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::{LazyLock, Mutex, MutexGuard, PoisonError};

#[derive(Default)]
struct SearchCancellations {
    last_id: jlong,
    active: HashMap<jlong, SearchCancellation>,
}

fn cancellations() -> MutexGuard<'static, SearchCancellations> {
    static CANCELLATIONS: LazyLock<Mutex<SearchCancellations>> = LazyLock::new(Mutex::default);
    CANCELLATIONS.lock().unwrap_or_else(PoisonError::into_inner)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_kiyori_platform_search_KiyoriNativeSearch_openSearchCancellation(
    _env: JNIEnv,
    _class: JClass,
) -> jlong {
    let mut registry = cancellations();
    let Some(id) = registry.last_id.checked_add(1) else {
        return 0;
    };
    registry.active.insert(id, SearchCancellation::default());
    registry.last_id = id;
    id
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_kiyori_platform_search_KiyoriNativeSearch_cancelSearch(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if let Some(cancellation) = cancellations().active.get(&handle) {
        cancellation.cancel();
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_kiyori_platform_search_KiyoriNativeSearch_closeSearchCancellation(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if let Some(cancellation) = cancellations().active.remove(&handle) {
        cancellation.cancel();
    }
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct WireResponse {
    success: bool,
    error: String,
    files_searched: usize,
    blocks: Vec<WireBlock>,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct WireBlock {
    file_path: String,
    first_match_line: usize,
    line_content: String,
    match_context: String,
    match_count: usize,
}

fn encode(result: Result<kiyori_search::SearchResponse, String>) -> String {
    let response = match result {
        Ok(response) => WireResponse {
            success: true,
            error: String::new(),
            files_searched: response.files_searched,
            blocks: response
                .blocks
                .into_iter()
                .map(|block| WireBlock {
                    file_path: block.file_path,
                    first_match_line: block.first_match_line,
                    line_content: block.line_content,
                    match_context: block.match_context,
                    match_count: block.match_count,
                })
                .collect(),
        },
        Err(error) => WireResponse {
            success: false,
            error,
            files_searched: 0,
            blocks: Vec::new(),
        },
    };
    // DTO 只有 String/整数/Vec；JSON 序列化没有自定义可失败分支。
    serde_json::to_string(&response).expect("search DTO is JSON serializable")
}

/// panic 必须止于 JNI 边界，不能展开至 JVM；失败保留既有机器可读结果格式。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_kiyori_platform_search_KiyoriNativeSearch_searchJson(
    env: JNIEnv,
    _class: JClass,
    path: JString,
    patterns: JObjectArray,
    file_pattern: JString,
    case_insensitive: jboolean,
    literal: jboolean,
    context_lines: jint,
    max_results: jint,
) -> jstring {
    search_json(
        env,
        None,
        path,
        patterns,
        file_pattern,
        case_insensitive,
        literal,
        context_lines,
        max_results,
    )
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_kiyori_platform_search_KiyoriNativeSearch_searchCancellableJson(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
    path: JString,
    patterns: JObjectArray,
    file_pattern: JString,
    case_insensitive: jboolean,
    literal: jboolean,
    context_lines: jint,
    max_results: jint,
) -> jstring {
    search_json(
        env,
        Some(handle),
        path,
        patterns,
        file_pattern,
        case_insensitive,
        literal,
        context_lines,
        max_results,
    )
}

#[allow(clippy::too_many_arguments)]
fn search_json(
    mut env: JNIEnv,
    handle: Option<jlong>,
    path: JString,
    patterns: JObjectArray,
    file_pattern: JString,
    case_insensitive: jboolean,
    literal: jboolean,
    context_lines: jint,
    max_results: jint,
) -> jstring {
    let json = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        encode((|| {
            // 只克隆单次搜索的信号，扫描期间不持有注册表锁。
            let cancellation = match handle {
                Some(id) => cancellations()
                    .active
                    .get(&id)
                    .cloned()
                    .ok_or("search cancellation handle is closed")?,
                None => SearchCancellation::default(),
            };
            let request = read_request(
                &mut env,
                &cancellation,
                path,
                patterns,
                file_pattern,
                case_insensitive != JNI_FALSE,
                literal != JNI_FALSE,
                context_lines.max(0) as usize,
                max_results.max(0) as usize,
            )?;
            search_with_cancellation(&request, &cancellation)
        })())
    }))
    .unwrap_or_else(|_| {
        encode(Err(
            "native search panicked; no partial result was returned".into(),
        ))
    });
    // JNI 分配失败时 JVM 持有 pending exception，不返回伪造成功或重试读取。
    if env.exception_check().unwrap_or(true) {
        return std::ptr::null_mut();
    }
    env.new_string(json)
        .map(|value| value.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

const MAX_PATH_UNITS: i32 = 64 * 1024;
const MAX_PATTERN_UNITS: i32 = kiyori_search::MAX_PATTERN_BYTES as i32;

/// 使用 JNI 原生 GetStringLength（无反射、无局部引用）在拷贝前检查长度上限，
/// 并通过 cesu8 严格拒绝孤立 UTF-16 代理项，与 kiyori_runtime_jni 边界契约保持一致。
fn read_java_string(
    env: &mut JNIEnv,
    source: &JString,
    max_units: i32,
    label: &str,
) -> Result<String, String> {
    if source.is_null() {
        return Err(format!("failed to read {label}: null string"));
    }
    let raw_env = env.get_raw();
    // SAFETY: source 已确认非空且为有效 JString，raw_env 为当前线程有效 JNIEnv*。
    let length = unsafe {
        let get_len = (**raw_env)
            .GetStringLength
            .ok_or_else(|| format!("failed to read {label}: missing GetStringLength"))?;
        get_len(raw_env, source.as_raw())
    };
    if length < 0 || length > max_units {
        return Err("search pattern input exceeds supported limits".into());
    }
    let java = env
        .get_string(source)
        .map_err(|error| format!("failed to read {label}: {error}"))?;
    cesu8::from_java_cesu8(java.to_bytes())
        .map(|value| value.into_owned())
        .map_err(|_| format!("failed to read {label}: invalid UTF-16 surrogate"))
}

#[allow(clippy::too_many_arguments)]
fn read_request(
    env: &mut JNIEnv,
    cancellation: &SearchCancellation,
    path: JString,
    patterns: JObjectArray,
    file_pattern: JString,
    case_insensitive: bool,
    literal: bool,
    context_lines: usize,
    max_results: usize,
) -> Result<SearchRequest, String> {
    cancellation.check()?;
    let path = read_java_string(env, &path, MAX_PATH_UNITS, "path")?;
    cancellation.check()?;
    let file_pattern = read_java_string(env, &file_pattern, MAX_PATH_UNITS, "file pattern")?;
    if patterns.is_null() {
        return Err("pattern is required".into());
    }
    let count = env
        .get_array_length(&patterns)
        .map_err(|error| format!("failed to read pattern count: {error}"))?;
    if count < 0 || count as usize > kiyori_search::MAX_PATTERNS {
        return Err("search pattern input exceeds supported limits".into());
    }
    let mut values = Vec::with_capacity(count as usize);
    let mut pattern_bytes = 0usize;
    for index in 0..count {
        cancellation.check()?;
        // 每个 pattern 的局部引用随 frame 回收，长数组不能耗尽 JNI local reference table。
        let value = env
            .with_local_frame(
                4,
                |env| -> Result<Result<String, String>, jni::errors::Error> {
                    let object = env.get_object_array_element(&patterns, index)?;
                    let string = JString::from(object);
                    Ok(read_java_string(
                        env,
                        &string,
                        MAX_PATTERN_UNITS,
                        &format!("pattern {index}"),
                    ))
                },
            )
            .map_err(|error| format!("failed to read pattern {index}: {error}"))??;
        pattern_bytes = pattern_bytes.saturating_add(value.len());
        if pattern_bytes > kiyori_search::MAX_PATTERN_BYTES {
            return Err("search pattern input exceeds supported limits".into());
        }
        if !value.trim().is_empty() {
            values.push(value);
        }
    }
    if path.trim().is_empty() {
        return Err("path is required".into());
    }
    Ok(SearchRequest {
        path: PathBuf::from(path),
        patterns: values,
        file_pattern,
        case_insensitive,
        literal,
        context_lines,
        max_results,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn encode_preserves_wire_contract_for_success_and_error() {
        let ok = encode(Ok(kiyori_search::SearchResponse {
            files_searched: 2,
            blocks: vec![kiyori_search::SearchBlock {
                file_path: "a.txt".into(),
                first_match_line: 3,
                line_content: "hit".into(),
                match_context: "ctx".into(),
                match_count: 1,
            }],
        }));
        assert!(ok.contains("\"success\":true"));
        assert!(ok.contains("\"filesSearched\":2"));
        assert!(ok.contains("\"firstMatchLine\":3"));

        let err = encode(Err("invalid input".into()));
        assert!(err.contains("\"success\":false"));
        assert!(err.contains("\"error\":\"invalid input\""));
        assert!(err.contains("\"blocks\":[]"));
    }
}
