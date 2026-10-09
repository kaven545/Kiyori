//! Kotlin 过渡消费者的薄 JNI 适配；搜索只由共享 kiyori_search 实现。
use jni::JNIEnv;
use jni::objects::{JClass, JObjectArray, JString};
use jni::sys::{JNI_FALSE, jboolean, jint, jstring};
use kiyori_search::{SearchRequest, search};
use serde::Serialize;
use std::path::PathBuf;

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
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    patterns: JObjectArray,
    file_pattern: JString,
    case_insensitive: jboolean,
    literal: jboolean,
    context_lines: jint,
    max_results: jint,
) -> jstring {
    let json = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let request = read_request(
            &mut env,
            path,
            patterns,
            file_pattern,
            case_insensitive != JNI_FALSE,
            literal != JNI_FALSE,
            context_lines.max(0) as usize,
            max_results.max(0) as usize,
        );
        encode(request.and_then(|request| search(&request)))
    }))
    .unwrap_or_else(|_| {
        encode(Err(
            "native search panicked; no partial result was returned".into(),
        ))
    });
    // JNI 分配失败时 JVM 持有 pending exception，不返回伪造成功或重试读取。
    env.new_string(json)
        .map(|value| value.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[allow(clippy::too_many_arguments)]
fn read_request(
    env: &mut JNIEnv,
    path: JString,
    patterns: JObjectArray,
    file_pattern: JString,
    case_insensitive: bool,
    literal: bool,
    context_lines: usize,
    max_results: usize,
) -> Result<SearchRequest, String> {
    let path: String = env
        .get_string(&path)
        .map_err(|error| format!("failed to read path: {error}"))?
        .into();
    let file_pattern: String = env
        .get_string(&file_pattern)
        .map_err(|error| format!("failed to read file pattern: {error}"))?
        .into();
    let count = env
        .get_array_length(&patterns)
        .map_err(|error| format!("failed to read pattern count: {error}"))?;
    if count as usize > kiyori_search::MAX_PATTERNS {
        return Err("search pattern input exceeds supported limits".into());
    }
    let mut values = Vec::with_capacity(count as usize);
    let mut pattern_bytes = 0usize;
    for index in 0..count {
        // 每个 pattern 的局部引用随 frame 回收，长数组不能耗尽 JNI local reference table。
        let value: String = env
            .with_local_frame(4, |env| -> jni::errors::Result<String> {
                let object = env.get_object_array_element(&patterns, index)?;
                let string = JString::from(object);
                Ok(env.get_string(&string)?.into())
            })
            .map_err(|error| format!("failed to read pattern {index}: {error}"))?;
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
