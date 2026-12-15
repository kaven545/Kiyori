use super::*;
use std::sync::atomic::{AtomicU64, Ordering};

static NEXT_FIXTURE: AtomicU64 = AtomicU64::new(0);

struct Fixture(PathBuf);

impl Fixture {
    fn new() -> Self {
        let path = std::env::temp_dir().join(format!(
            "kiyori-grep-{}-{}",
            std::process::id(),
            NEXT_FIXTURE.fetch_add(1, Ordering::Relaxed)
        ));
        std::fs::create_dir(&path).unwrap();
        Self(path)
    }

    fn write(&self, name: &str, content: &[u8]) -> PathBuf {
        let path = self.0.join(name);
        std::fs::create_dir_all(path.parent().unwrap()).unwrap();
        std::fs::write(&path, content).unwrap();
        path
    }

    fn options(&self, path: PathBuf) -> SearchRequest {
        SearchRequest {
            path,
            patterns: vec!["needle".into()],
            file_pattern: "*".into(),
            case_insensitive: false,
            literal: false,
            context_lines: 1,
            max_results: 100,
        }
    }
}

impl Drop for Fixture {
    fn drop(&mut self) {
        // 只清理由本测试独占创建的临时目录。
        std::fs::remove_dir_all(&self.0).unwrap();
    }
}

#[test]
fn mapped_root_file_preserves_line_numbers_and_context() {
    let fixture = Fixture::new();
    let path = fixture.write("ubuntu/root/build_final.py", b"before\nneedle\nafter\n");
    let response = search_fixture(fixture.options(path.clone())).unwrap();
    assert_eq!(response.files_searched, 1);
    assert_eq!(response.blocks.len(), 1);
    let block = &response.blocks[0];
    assert_eq!(block.file_path, path.to_string_lossy());
    assert_eq!(block.first_match_line, 2);
    assert_eq!(
        block.match_context,
        "     1| before\n     2|>needle\n     3| after"
    );
}

#[test]
fn directory_filter_case_and_binary_detection_work() {
    let fixture = Fixture::new();
    fixture.write("src/a.py", b"NEEDLE\n");
    fixture.write("src/a.txt", b"needle\n");
    fixture.write("src/binary.py", b"needle\0\n");
    fixture.write("backup/old.py", b"needle\n");
    let mut options = fixture.options(fixture.0.clone());
    options.file_pattern = "*.py".into();
    options.case_insensitive = true;
    let response = search_fixture(options).unwrap();
    assert_eq!(response.blocks.len(), 1);
    assert!(response.blocks[0].file_path.ends_with("a.py"));
}

#[test]
fn no_match_is_success_and_missing_path_is_error() {
    let fixture = Fixture::new();
    let path = fixture.write("plain.py", b"other\n");
    assert!(
        search_fixture(fixture.options(path))
            .unwrap()
            .blocks
            .is_empty()
    );
    assert!(search_fixture(fixture.options(fixture.0.join("missing.py"))).is_err());
}

#[test]
fn malformed_regex_and_glob_are_errors() {
    let fixture = Fixture::new();
    let path = fixture.write("plain.py", b"needle\n");
    let mut options = fixture.options(path.clone());
    options.patterns = vec!["[".into()];
    assert!(search_fixture(options).is_err());
    let mut options = fixture.options(path);
    options.file_pattern = "[".into();
    assert!(search_fixture(options).is_err());
}

#[test]
fn explicit_file_with_glob_metacharacters_is_not_a_directory_filter() {
    let fixture = Fixture::new();
    let path = fixture.write("project a/文件[1].py", b"needle\n");
    assert_eq!(
        search_fixture(fixture.options(path)).unwrap().blocks.len(),
        1
    );
}

#[test]
fn max_results_limits_files_and_zero_returns_empty() {
    let fixture = Fixture::new();
    fixture.write("a.py", b"needle\n");
    fixture.write("b.py", b"needle\n");
    let mut options = fixture.options(fixture.0.clone());
    options.max_results = 1;
    assert_eq!(search_fixture(options).unwrap().blocks.len(), 1);
    let mut options = fixture.options(fixture.0.clone());
    options.max_results = 0;
    assert!(search_fixture(options).unwrap().blocks.is_empty());
}

fn search_fixture(request: SearchRequest) -> Result<SearchResponse, String> {
    search(&request)
}

#[test]
fn literal_patterns_do_not_interpret_regex_metacharacters() {
    let fixture = Fixture::new();
    let path = fixture.write("literal.txt", b"needle[1]\nneedle1\n");
    let mut request = fixture.options(path);
    request.patterns = vec!["needle[1]".into()];
    request.literal = true;
    let block = search(&request).unwrap().blocks.remove(0);
    assert_eq!(block.first_match_line, 1);
    assert_eq!(block.match_count, 1);
}

#[test]
fn streaming_context_matches_existing_union_and_unicode_preview_rules() {
    let legacy_clip_text = |text: &str, limit| {
        let mut chars = text.chars();
        let mut result: String = chars.by_ref().take(limit).collect();
        if chars.next().is_some() {
            result.push_str("...");
        }
        result
    };
    let fixture = Fixture::new();
    let text = (0..150)
        .map(|number| {
            let marker = if number % 7 == 0 { "needle" } else { "plain" };
            format!("{number} {marker} {}", "中文🙂".repeat(number % 130))
        })
        .collect::<Vec<_>>()
        .join("\n");
    let path = fixture.write("unicode.txt", text.as_bytes());
    let lines: Vec<_> = text.lines().collect();
    let hits: Vec<_> = lines
        .iter()
        .enumerate()
        .filter(|(_, line)| line.contains("needle"))
        .map(|(index, _)| index + 1)
        .collect();
    for count in [0, 1, 3, 20, 4096] {
        let mut request = fixture.options(path.clone());
        request.context_lines = count;
        let block = search(&request).unwrap().blocks.remove(0);
        // 原实现按全文件集合合并上下文，此处按真实 1-based 行号与匹配标记比对 parity。
        let hit_set: std::collections::BTreeSet<_> = hits.iter().copied().collect();
        let mut indexes = std::collections::BTreeSet::new();
        for number in &hits {
            indexes.extend(number.saturating_sub(count).max(1)..=(number + count).min(lines.len()));
        }
        let mut expected = ContextPreview::default();
        let mut previous = 0usize;
        for number in indexes {
            if previous > 0 && number > previous + 1 {
                expected.push_separator();
            }
            let clipped = legacy_clip_text(lines[number - 1], 400);
            expected.push_numbered_line(number, hit_set.contains(&number), &clipped);
            previous = number;
        }
        assert_eq!(block.match_context, expected.finish(), "context={count}");
        assert_eq!(block.match_count, hits.len());
        let digest = hits
            .iter()
            .take(5)
            .map(|number| legacy_clip_text(lines[number - 1], 80))
            .collect::<Vec<_>>()
            .join(" | ");
        assert_eq!(
            block.line_content,
            format!(
                "{} matches: {}...",
                hits.len(),
                legacy_clip_text(&digest, 200)
            )
        );
    }
}

#[test]
fn enormous_line_fails_explicitly_without_partial_match() {
    let fixture = Fixture::new();
    let mut bytes = vec![b'x'; MAX_LINE_BYTES + 1];
    bytes[..6].copy_from_slice(b"needle");
    let path = fixture.write("large-line.txt", &bytes);
    assert!(
        search(&fixture.options(path))
            .unwrap_err()
            .contains("no partial result")
    );
}

#[test]
fn read_failure_after_a_match_is_not_reported_as_success() {
    struct BrokenReader(bool);
    impl std::io::Read for BrokenReader {
        fn read(&mut self, output: &mut [u8]) -> std::io::Result<usize> {
            if self.0 {
                return Err(std::io::Error::other("injected read failure"));
            }
            self.0 = true;
            output[..7].copy_from_slice(b"needle\n");
            Ok(7)
        }
    }
    let mut reader = BufReader::new(BrokenReader(false));
    let request = SearchRequest {
        path: "broken".into(),
        patterns: vec!["needle".into()],
        file_pattern: "*".into(),
        case_insensitive: false,
        literal: false,
        context_lines: 1,
        max_results: 100,
    };
    let mut bytes = Vec::new();
    let result = search_reader(
        &request.path,
        &mut reader,
        &mut bytes,
        &build_matchers(&request, &SearchCancellation::default()).unwrap(),
        1,
        &SearchCancellation::default(),
    );
    assert!(result.unwrap_err().contains("injected read failure"));
}

#[test]
fn many_matching_lines_count_all_hits_with_bounded_result_preview() {
    struct RepeatedLines {
        remaining: usize,
    }
    impl std::io::Read for RepeatedLines {
        fn read(&mut self, output: &mut [u8]) -> std::io::Result<usize> {
            let count = (output.len() / 7).min(self.remaining);
            for line in output[..count * 7].as_chunks_mut::<7>().0 {
                line.copy_from_slice(b"needle\n");
            }
            self.remaining -= count;
            Ok(count * 7)
        }
    }
    let request = SearchRequest {
        path: "stream".into(),
        patterns: vec!["needle".into()],
        file_pattern: "*".into(),
        case_insensitive: false,
        literal: false,
        context_lines: 3,
        max_results: 100,
    };
    let mut reader = BufReader::new(RepeatedLines { remaining: 100_000 });
    let mut bytes = Vec::new();
    let block = search_reader(
        &request.path,
        &mut reader,
        &mut bytes,
        &build_matchers(&request, &SearchCancellation::default()).unwrap(),
        3,
        &SearchCancellation::default(),
    )
    .unwrap()
    .unwrap();
    assert_eq!(block.match_count, 100_000);
    assert!(block.match_context.chars().count() <= 4004);
    assert!(block.match_context.ends_with("..."));
    assert!(block.line_content.starts_with("100000 matches:"));
}

#[test]
fn unsupported_request_sizes_fail_instead_of_silent_clamping() {
    let fixture = Fixture::new();
    for (context, results) in [(4097, 100), (3, 10_001)] {
        let mut request = fixture.options(fixture.0.clone());
        request.context_lines = context;
        request.max_results = results;
        assert!(search(&request).unwrap_err().contains("exceeds"));
    }
}

#[test]
fn final_line_crlf_and_invalid_utf8_keep_existing_projection() {
    let fixture = Fixture::new();
    let path = fixture.write("encoding.txt", b"before\r\nneedle\xff\r\nend");
    let block = search(&fixture.options(path)).unwrap().blocks.remove(0);
    assert_eq!(block.line_content, "needle\u{fffd}");
    assert_eq!(
        block.match_context,
        "     1| before\n     2|>needle\u{fffd}\n     3| end"
    );
}

#[test]
fn multi_match_file_preserves_exact_line_numbers_markers_separators_and_counts() {
    let fixture = Fixture::new();
    let content = [
        "line01 filler",
        "line02 filler",
        "line03 NEEDLE one",
        "line04 filler",
        "line05 filler",
        "line06 filler",
        "line07 NEEDLE two",
        "line08 filler",
        "line09 filler",
        "line10 end",
    ]
    .join("\n")
        + "\n";
    let path = fixture.write("grep-probe.txt", content.as_bytes());

    let mut req0 = fixture.options(path.clone());
    req0.patterns = vec!["NEEDLE".into()];
    req0.context_lines = 0;
    let block0 = search(&req0).unwrap().blocks.remove(0);
    assert_eq!(block0.match_count, 2);
    assert_eq!(block0.first_match_line, 3);
    assert_eq!(
        block0.match_context,
        "     3|>line03 NEEDLE one\n--\n     7|>line07 NEEDLE two"
    );

    let mut req2 = fixture.options(path.clone());
    req2.patterns = vec!["NEEDLE".into()];
    req2.context_lines = 2;
    let block2 = search(&req2).unwrap().blocks.remove(0);
    assert_eq!(block2.match_count, 2);
    assert_eq!(block2.first_match_line, 3);
    assert_eq!(
        block2.match_context,
        [
            "     1| line01 filler",
            "     2| line02 filler",
            "     3|>line03 NEEDLE one",
            "     4| line04 filler",
            "     5| line05 filler",
            "     6| line06 filler",
            "     7|>line07 NEEDLE two",
            "     8| line08 filler",
            "     9| line09 filler",
        ]
        .join("\n")
    );

    let mut req_filler = fixture.options(path);
    req_filler.patterns = vec!["filler".into()];
    req_filler.context_lines = 0;
    let block_filler = search(&req_filler).unwrap().blocks.remove(0);
    assert_eq!(block_filler.match_count, 7);
    assert_eq!(block_filler.first_match_line, 1);
    assert!(block_filler.match_context.contains("     1|>line01 filler"));
    assert!(block_filler.match_context.contains("     9|>line09 filler"));
    assert!(!block_filler.match_context.contains("NEEDLE"));
}

#[test]
fn historical_control_and_backup_directories_remain_excluded() {
    let fixture = Fixture::new();
    for path in [
        ".operit/config.txt",
        "nested/.backup/old.txt",
        "backup/old.txt",
        "src/current.txt",
    ] {
        fixture.write(path, b"needle\n");
    }
    let response = search(&fixture.options(fixture.0.clone())).unwrap();
    assert_eq!(response.blocks.len(), 1);
    assert!(response.blocks[0].file_path.ends_with("current.txt"));
}

#[test]
fn excluded_directories_are_pruned_before_visiting_children_but_not_similar_files() {
    let fixture = Fixture::new();
    for directory in EXCLUDED_DIRECTORIES {
        fixture.write(&format!("nested/{directory}/deep/old.txt"), b"needle\n");
    }
    fixture.write("src/current.txt", b"needle\n");
    fixture.write("src/backup", b"needle\n");
    fixture.write("backup-copy/current.txt", b"needle\n");
    let entries: Vec<_> = search_walker(&fixture.0)
        .build()
        .map(|entry| {
            entry
                .unwrap()
                .path()
                .strip_prefix(&fixture.0)
                .unwrap()
                .to_path_buf()
        })
        .collect();
    assert!(
        entries
            .iter()
            .all(|path| !path.ends_with("deep") && !path.ends_with("old.txt"))
    );
    assert!(entries.contains(&PathBuf::from("src/backup")));
    let response = search(&fixture.options(fixture.0.clone())).unwrap();
    assert_eq!(response.files_searched, 3);
    assert_eq!(response.blocks.len(), 3);
}

#[test]
fn vcs_metadata_directories_are_pruned_even_with_hidden_filter_disabled() {
    let fixture = Fixture::new();
    for path in [
        ".git/logs/HEAD",
        ".hg/store/data.txt",
        ".svn/pristine/entry",
        "nested/.git/objects/pack/entry",
        "nested/.hg/log",
        "nested/.svn/tmp/entry",
        ".gitignore",
    ] {
        fixture.write(path, b"needle\n");
    }
    fixture.write("src/current.txt", b"needle\n");
    let entries: Vec<_> = search_walker(&fixture.0)
        .build()
        .map(|entry| {
            entry
                .unwrap()
                .path()
                .strip_prefix(&fixture.0)
                .unwrap()
                .to_path_buf()
        })
        .collect();
    assert!(
        entries.iter().all(|path| !path
            .components()
            .any(|part| { matches!(part.as_os_str().to_str(), Some(".git" | ".hg" | ".svn")) })),
        "VCS metadata was visited: {entries:?}"
    );
    let response = search(&fixture.options(fixture.0.clone())).unwrap();
    assert_eq!(response.files_searched, 2);
    assert_eq!(response.blocks.len(), 2);
    let paths: Vec<_> = response
        .blocks
        .iter()
        .map(|block| block.file_path.as_str())
        .collect();
    assert!(paths.iter().any(|path| path.ends_with(".gitignore")));
    assert!(paths.iter().any(|path| path.ends_with("current.txt")));
}

#[test]
fn root_gitignore_excludes_ignored_directories_but_keeps_hidden_sources() {
    let fixture = Fixture::new();
    fixture.write(".git/HEAD", b"ref: refs/heads/main\nneedle\n");
    fixture.write(".gitignore", b"artifacts/\n*.generated.py\n");
    fixture.write("artifacts/out.py", b"needle\n");
    fixture.write("nested/artifacts/out.py", b"needle\n");
    fixture.write("src/ignored.generated.py", b"needle\n");
    fixture.write("src/current.py", b"needle\n");
    fixture.write(".hidden/source.py", b"needle\n");
    fixture.write(".github/workflows/ci.yml", b"needle\n");
    fixture.write(".env.example", b"needle\n");

    let response = search(&fixture.options(fixture.0.clone())).unwrap();
    let mut paths: Vec<_> = response
        .blocks
        .iter()
        .map(|block| block.file_path.replace('\\', "/"))
        .collect();
    paths.sort();
    // `.gitignore` itself is readable and searched; only files containing the pattern enter blocks.
    assert_eq!(response.files_searched, 5, "paths: {paths:?}");
    assert_eq!(paths.len(), 4);
    assert!(paths.iter().all(|path| !path.contains("/artifacts/")));
    assert!(paths.iter().all(|path| !path.ends_with(".generated.py")));
    assert!(
        paths
            .iter()
            .any(|path| path.ends_with("/.hidden/source.py"))
    );
    assert!(
        paths
            .iter()
            .any(|path| path.ends_with("/.github/workflows/ci.yml"))
    );
    assert!(paths.iter().any(|path| path.ends_with("/.env.example")));
    assert!(paths.iter().any(|path| path.ends_with("/src/current.py")));

    let explicit_ignored = search(&fixture.options(fixture.0.join("artifacts/out.py"))).unwrap();
    assert_eq!(explicit_ignored.files_searched, 1);
    assert_eq!(explicit_ignored.blocks.len(), 1);
}

#[test]
fn explicit_hidden_files_and_search_roots_keep_explicit_file_semantics() {
    let fixture = Fixture::new();
    let hidden_file = fixture.write(".env.example", b"needle\n");
    fixture.write("src/current.py", b"other\n");
    let explicit_file = search(&fixture.options(hidden_file.clone())).unwrap();
    assert_eq!(explicit_file.files_searched, 1);
    assert_eq!(explicit_file.blocks.len(), 1);
    assert_eq!(
        explicit_file.blocks[0].file_path,
        hidden_file.to_string_lossy()
    );

    let directory = fixture.0.join(".hidden");
    fixture.write(".hidden/source.py", b"needle\n");
    let explicit_directory = search(&fixture.options(directory)).unwrap();
    assert_eq!(explicit_directory.files_searched, 1);
    assert!(
        explicit_directory.blocks[0]
            .file_path
            .ends_with("source.py")
    );
}

#[test]
fn cancelled_search_does_not_start_or_return_partial_results() {
    let fixture = Fixture::new();
    let cancellation = SearchCancellation::default();
    cancellation.cancel();
    let request = fixture.options(fixture.write("sample.txt", b"needle\n"));
    assert_eq!(
        search_with_cancellation(&request, &cancellation).unwrap_err(),
        "code search cancelled"
    );
}

#[test]
fn cancellation_during_fill_precedes_new_bytes_eof_and_io_errors() {
    struct CancelOnFill {
        signal: SearchCancellation,
        result: std::io::Result<&'static [u8]>,
    }
    impl std::io::Read for CancelOnFill {
        fn read(&mut self, output: &mut [u8]) -> std::io::Result<usize> {
            self.signal.cancel();
            let bytes = std::mem::replace(&mut self.result, Ok(&[]))?;
            output[..bytes.len()].copy_from_slice(bytes);
            Ok(bytes.len())
        }
    }
    for result in [
        Ok(b"needle\n".as_slice()),
        Ok(&[]),
        Err(std::io::Error::other("late I/O")),
    ] {
        let signal = SearchCancellation::default();
        let mut reader = BufReader::new(CancelOnFill {
            signal: signal.clone(),
            result,
        });
        let mut bytes = Vec::new();
        assert_eq!(
            read_line(Path::new("fixture"), &mut reader, &mut bytes, &signal),
            Err("code search cancelled".into())
        );
        assert!(bytes.is_empty(), "copied data after cancellation");
    }
}

#[test]
fn cancellation_during_read_stops_before_publishing_a_match() {
    struct CancelReader(SearchCancellation);
    impl std::io::Read for CancelReader {
        fn read(&mut self, output: &mut [u8]) -> std::io::Result<usize> {
            self.0.cancel();
            output[..7].copy_from_slice(b"needle\n");
            Ok(7)
        }
    }
    let control = SearchCancellation::default();
    let mut reader = BufReader::new(CancelReader(control.clone()));
    let fixture = Fixture::new();
    let request = fixture.options("stream".into());
    let mut bytes = Vec::new();
    let error = search_reader(
        &request.path,
        &mut reader,
        &mut bytes,
        &build_matchers(&request, &control).unwrap(),
        1,
        &control,
    )
    .unwrap_err();
    assert_eq!(error, "code search cancelled");
    assert!(bytes.is_empty());
}
