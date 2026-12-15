//! 跨平台代码搜索算法。调用方负责资源授权与 Linux/Android 路径映射。
//!
//! 本 crate 不持有会话、数据库或授权副本；所有读取失败显式返回，不能伪装为无匹配。

use globset::{Glob, GlobSet, GlobSetBuilder};
use grep_matcher::Matcher;
use grep_regex::{RegexMatcher, RegexMatcherBuilder};
use ignore::WalkBuilder;
use std::collections::VecDeque;
use std::fs::File;
use std::io::{BufRead, BufReader};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, LazyLock};

/// 每次操作独享；clone 仅共享该操作的取消信号，不复制文件或授权事实。
#[derive(Clone, Default)]
pub struct SearchCancellation(Arc<AtomicBool>);

impl SearchCancellation {
    pub fn cancel(&self) {
        self.0.store(true, Ordering::Relaxed);
    }

    /// 宿主转换请求与核心扫描使用同一取消信号和诊断。
    pub fn check(&self) -> Result<(), String> {
        if self.0.load(Ordering::Relaxed) {
            Err("code search cancelled".into())
        } else {
            Ok(())
        }
    }
}

pub const MAX_LINE_BYTES: usize = 8 * 1024 * 1024;
const MAX_CONTEXT_LINES: usize = 4096;
const MAX_RESULT_FILES: usize = 10_000;
pub const MAX_PATTERNS: usize = 1024;
pub const MAX_PATTERN_BYTES: usize = 1024 * 1024;
// hidden(false) 保留合法隐藏源码，因此 VCS 元数据目录必须在这里显式剪枝；
// 不能依赖 ignore 的隐藏过滤，否则 .git/logs 等会被当作普通文本扫描。
const EXCLUDED_DIRECTORIES: &[&str] = &[".backup", ".operit", "backup", ".git", ".hg", ".svn"];

#[derive(Debug, Clone)]
pub struct SearchRequest {
    pub path: PathBuf,
    pub patterns: Vec<String>,
    pub file_pattern: String,
    pub case_insensitive: bool,
    pub literal: bool,
    pub context_lines: usize,
    pub max_results: usize,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SearchResponse {
    pub files_searched: usize,
    pub blocks: Vec<SearchBlock>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SearchBlock {
    pub file_path: String,
    pub first_match_line: usize,
    pub line_content: String,
    pub match_context: String,
    pub match_count: usize,
}

/// 保持现有逐文件结果与预览语义，扫描内存不随文件行数或匹配数增长。
pub fn search(request: &SearchRequest) -> Result<SearchResponse, String> {
    search_with_cancellation(request, &SearchCancellation::default())
}

pub fn search_with_cancellation(
    request: &SearchRequest,
    cancellation: &SearchCancellation,
) -> Result<SearchResponse, String> {
    cancellation.check()?;
    validate_request(request)?;
    let matchers = build_matchers(request, cancellation)?;
    let include_globs = build_include_globs(&request.file_pattern)?;
    let exclude_globs = exclude_globs();
    let mut response = SearchResponse {
        files_searched: 0,
        blocks: Vec::new(),
    };
    if request.max_results == 0 {
        return Ok(response);
    }
    let walker = search_walker(&request.path);
    // 跨文件复用行读取缓冲区，避免扫描大目录时反复分配/释放堆内存。
    let mut line_buffer = Vec::with_capacity(4096);
    for entry in walker.build() {
        cancellation.check()?;
        let entry = entry.map_err(|error| error.to_string())?;
        if !entry.file_type().is_some_and(|kind| kind.is_file()) {
            continue;
        }
        let path = entry.path();
        if !path_matches(path, &request.path, include_globs.as_ref(), exclude_globs) {
            continue;
        }
        // 同一打开句柄用于二进制判断与搜索，避免重新打开造成的替换竞态。
        let opened = File::open(path);
        cancellation.check()?;
        let file = opened.map_err(|error| format!("failed to open {}: {error}", path.display()))?;
        let mut reader = BufReader::with_capacity(32 * 1024, file);
        let prefix = read_segment(path, &mut reader, cancellation)?;
        if prefix.contains(&0) {
            continue;
        }
        response.files_searched += 1;
        if let Some(block) = search_reader(
            path,
            &mut reader,
            &mut line_buffer,
            &matchers,
            request.context_lines,
            cancellation,
        )? {
            response.blocks.push(block);
            if response.blocks.len() >= request.max_results {
                break;
            }
        }
        if line_buffer.capacity() > 64 * 1024 {
            line_buffer = Vec::with_capacity(4096);
        }
    }
    cancellation.check()?;
    Ok(response)
}

fn search_walker(root: &Path) -> WalkBuilder {
    let mut walker = WalkBuilder::new(root);
    walker
        .hidden(false)
        .git_ignore(true)
        .git_global(true)
        .git_exclude(true)
        .parents(true)
        .filter_entry(|entry| {
            // 这些目录的所有后代均由既有 glob 排除；必须在下降前剪枝，
            // 否则无用 I/O 和排除目录中的读取错误仍会影响有效搜索。
            // 显式根沿用 walker 的原行为；文件名同名也不改变其匹配语义。
            entry.depth() == 0
                || !entry.file_type().is_some_and(|kind| kind.is_dir())
                || !entry
                    .file_name()
                    .to_str()
                    .is_some_and(|name| EXCLUDED_DIRECTORIES.contains(&name))
        });
    walker
}

fn validate_request(request: &SearchRequest) -> Result<(), String> {
    if request.path.as_os_str().is_empty() {
        return Err("path is required".into());
    }
    if request.patterns.is_empty()
        || request
            .patterns
            .iter()
            .all(|pattern| pattern.trim().is_empty())
    {
        return Err("pattern is required".into());
    }
    if request.patterns.len() > MAX_PATTERNS
        || request
            .patterns
            .iter()
            .try_fold(0usize, |total, value| total.checked_add(value.len()))
            .is_none_or(|total| total > MAX_PATTERN_BYTES)
    {
        return Err("search pattern input exceeds supported limits".into());
    }
    if request.context_lines > MAX_CONTEXT_LINES {
        return Err("context_lines exceeds 4096".into());
    }
    if request.max_results > MAX_RESULT_FILES {
        return Err("max_results exceeds 10000".into());
    }
    Ok(())
}

fn build_matchers(
    request: &SearchRequest,
    cancellation: &SearchCancellation,
) -> Result<Vec<RegexMatcher>, String> {
    request
        .patterns
        .iter()
        .filter(|pattern| !pattern.trim().is_empty())
        .map(|pattern| {
            cancellation.check()?;
            let mut builder = RegexMatcherBuilder::new();
            builder
                .case_insensitive(request.case_insensitive)
                .fixed_strings(request.literal);
            builder
                .build(pattern)
                .map_err(|error| format!("invalid regex `{pattern}`: {error}"))
        })
        .collect()
}

fn build_include_globs(file_pattern: &str) -> Result<Option<GlobSet>, String> {
    let pattern = file_pattern.trim();
    if pattern.is_empty() || pattern == "*" {
        return Ok(None);
    }
    let mut builder = GlobSetBuilder::new();
    builder.add(Glob::new(pattern).map_err(|error| error.to_string())?);
    if !pattern.contains('/') && !pattern.contains('\\') {
        builder.add(Glob::new(&format!("**/{pattern}")).map_err(|error| error.to_string())?);
    }
    builder.build().map(Some).map_err(|error| error.to_string())
}

fn exclude_globs() -> &'static GlobSet {
    static EXCLUDE_GLOBS: LazyLock<GlobSet> = LazyLock::new(|| {
        let mut builder = GlobSetBuilder::new();
        // .operit 仅为旧工作区控制目录的读取排除，不创建或写入历史路径。
        for directory in EXCLUDED_DIRECTORIES {
            for pattern in [format!("{directory}/**"), format!("**/{directory}/**")] {
                builder.add(Glob::new(&pattern).expect("constant exclude glob"));
            }
        }
        builder.build().expect("constant exclude globset")
    });
    &EXCLUDE_GLOBS
}

fn path_matches(
    path: &Path,
    root: &Path,
    include_globs: Option<&GlobSet>,
    exclude_globs: &GlobSet,
) -> bool {
    let relative = path.strip_prefix(root).unwrap_or(path);
    if exclude_globs.is_match(relative) || exclude_globs.is_match(path) {
        return false;
    }
    include_globs.is_none_or(|globs| globs.is_match(relative) || globs.is_match(path))
}

/// 阻塞读取期间可能已取消。先核对信号，再处理返回的字节、EOF 或 I/O 错误。
fn read_segment<'a>(
    path: &Path,
    reader: &'a mut impl BufRead,
    cancellation: &SearchCancellation,
) -> Result<&'a [u8], String> {
    cancellation.check()?;
    let result = reader.fill_buf();
    cancellation.check()?;
    result.map_err(|error| format!("failed to read {}: {error}", path.display()))
}

/// 从 fill_buf 分段读取；单行超过明确上限就失败，不能静默截断后继续匹配。
fn read_line(
    path: &Path,
    reader: &mut impl BufRead,
    bytes: &mut Vec<u8>,
    cancellation: &SearchCancellation,
) -> Result<bool, String> {
    bytes.clear();
    loop {
        let available = read_segment(path, reader, cancellation)?;
        if available.is_empty() {
            return Ok(!bytes.is_empty());
        }
        let newline = available.iter().position(|byte| *byte == b'\n');
        let count = newline.unwrap_or(available.len());
        if bytes.len().saturating_add(count) > MAX_LINE_BYTES {
            return Err(format!(
                "failed to read {}: search line exceeds {MAX_LINE_BYTES} bytes; no partial result was returned",
                path.display()
            ));
        }
        bytes.extend_from_slice(&available[..count]);
        reader.consume(count + usize::from(newline.is_some()));
        if newline.is_some() {
            return Ok(true);
        }
    }
}

fn search_reader(
    path: &Path,
    reader: &mut impl BufRead,
    bytes: &mut Vec<u8>,
    matchers: &[RegexMatcher],
    context_lines: usize,
    cancellation: &SearchCancellation,
) -> Result<Option<SearchBlock>, String> {
    let mut previous = VecDeque::<(usize, String)>::new();
    let mut context = ContextPreview::default();
    let mut last_context_line = 0;
    let mut following_until = 0;
    let mut line_number = 0usize;
    let mut match_count = 0usize;
    let mut first_match_line = 0;
    let mut first_preview = String::new();
    let mut digest = Vec::with_capacity(5);
    while read_line(path, reader, bytes, cancellation)? {
        line_number += 1;
        let text = String::from_utf8_lossy(bytes);
        let text = text.trim_end_matches('\r');
        let mut matched = false;
        for (index, matcher) in matchers.iter().enumerate() {
            // read_line 已检查当前行。额外检查只用于同一行的后续匹配模式。
            if index != 0 {
                cancellation.check()?;
            }
            if matcher
                .is_match(text.as_bytes())
                .map_err(|error| format!("search matcher failed: {error}"))?
            {
                matched = true;
                break;
            }
        }
        if matched {
            match_count += 1;
            if first_match_line == 0 {
                first_match_line = line_number;
                first_preview = clip_text(text, 300);
            }
            if digest.len() < 5 {
                digest.push(clip_text(text, 80));
            }
            if !context.overflow {
                for (number, preview) in &previous {
                    if *number > last_context_line {
                        if last_context_line > 0 && *number > last_context_line + 1 {
                            context.push_separator();
                        }
                        context.push_numbered_line(*number, false, preview);
                        last_context_line = *number;
                    }
                }
            }
            following_until = line_number.saturating_add(context_lines);
        }
        // 上下文已满（4000 字符）或不需要收集上下文时跳过每行 String 分配，
        // 避免在扫描非匹配大文件时产生大量无用堆分配。
        if !context.overflow {
            let need_output = line_number <= following_until;
            let need_ring = context_lines > 0;
            if need_output || need_ring {
                // 窗口已满时复用淘汰行的容量。旧预览已在上方按序处理，可以安全覆盖。
                let mut preview = if need_ring && previous.len() == context_lines {
                    let (_, mut preview) = previous.pop_front().expect("context window is full");
                    preview.clear();
                    preview
                } else {
                    String::new()
                };
                push_clipped_text(&mut preview, text, 400);
                if need_output {
                    if last_context_line > 0 && line_number > last_context_line + 1 {
                        context.push_separator();
                    }
                    context.push_numbered_line(line_number, matched, &preview);
                    last_context_line = line_number;
                }
                if need_ring {
                    previous.push_back((line_number, preview));
                }
            }
        }
    }
    cancellation.check()?;
    if match_count == 0 {
        return Ok(None);
    }
    let line_content = if match_count == 1 {
        first_preview
    } else {
        format!(
            "{match_count} matches: {}...",
            clip_text(&digest.join(" | "), 200)
        )
    };
    Ok(Some(SearchBlock {
        file_path: path.to_string_lossy().into_owned(),
        first_match_line,
        line_content,
        match_context: context.finish(),
        match_count,
    }))
}

#[derive(Default)]
struct ContextPreview {
    text: String,
    chars: usize,
    lines: usize,
    overflow: bool,
    overflow_at_line_boundary: bool,
}

impl ContextPreview {
    const MAX_CHARS: usize = 4000;

    fn push_separator(&mut self) {
        if self.overflow {
            return;
        }
        let needed = usize::from(self.lines > 0) + 2;
        if self.chars + needed > Self::MAX_CHARS {
            self.overflow = true;
            self.overflow_at_line_boundary = true;
            return;
        }
        if self.lines > 0 {
            self.text.push('\n');
            self.chars += 1;
        }
        self.lines += 1;
        self.text.push_str("--");
        self.chars += 2;
    }

    // 统一在搜索阶段输出真实 1-based 行号与匹配标记（|> 为命中行，| 为上下文行），
    // 避免上层按中心行反推导致行号偏移、负数行号及误标非匹配行。
    fn push_numbered_line(&mut self, line_number: usize, matched: bool, content: &str) {
        if self.overflow {
            return;
        }
        let marker = if matched { "|>" } else { "| " };
        let prefix = format!("{line_number:>6}{marker}");
        let prefix_chars = prefix.chars().count();
        let newline_chars = usize::from(self.lines > 0);
        if self.chars + newline_chars + prefix_chars > Self::MAX_CHARS {
            self.overflow = true;
            self.overflow_at_line_boundary = true;
            return;
        }
        if self.lines > 0 {
            self.text.push('\n');
            self.chars += 1;
        }
        self.lines += 1;
        self.text.push_str(&prefix);
        self.chars += prefix_chars;
        self.push(content);
    }

    fn push(&mut self, text: &str) {
        if self.overflow {
            return;
        }
        for character in text.chars() {
            if self.chars == Self::MAX_CHARS {
                self.overflow = true;
                self.overflow_at_line_boundary = false;
                return;
            }
            self.text.push(character);
            self.chars += 1;
        }
    }

    fn finish(mut self) -> String {
        if self.overflow {
            if self.overflow_at_line_boundary && !self.text.is_empty() {
                self.text.push_str("\n...");
            } else {
                self.text.push_str("...");
            }
        }
        self.text
    }
}

fn clip_text(text: &str, max_chars: usize) -> String {
    let mut result = String::new();
    push_clipped_text(&mut result, text, max_chars);
    result
}

fn push_clipped_text(result: &mut String, text: &str, max_chars: usize) {
    if text.len() <= max_chars {
        result.push_str(text);
        return;
    }
    if let Some((end, _)) = text.char_indices().nth(max_chars) {
        result.push_str(&text[..end]);
        result.push_str("...");
    } else {
        result.push_str(text);
    }
}

#[cfg(test)]
mod tests;
