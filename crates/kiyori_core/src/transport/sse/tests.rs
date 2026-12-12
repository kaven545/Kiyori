use super::*;

fn decode(bytes: &[u8]) -> (Vec<SseEvent>, SseDecoder) {
    let mut decoder = SseDecoder::new();
    let events = bytes
        .iter()
        .filter_map(|byte| decoder.push(*byte).unwrap())
        .collect();
    (events, decoder)
}

#[test]
fn unicode_bom_line_endings_and_multiline_are_preserved() {
    let (events, mut decoder) =
        decode("\u{feff}:ping\r\ndata: 中文\rdata: 😀\n\rdata: [DONE]\n\n".as_bytes());
    assert_eq!(events[0].data, "中文\n😀");
    assert_eq!(events[1].data, "[DONE]");
    assert_eq!(decoder.finish(), Ok(SseEnd::AtBoundary));
}

#[test]
fn empty_data_differs_from_no_data_and_type_resets() {
    let (events, _) = decode(b"event: ignored\n\nevent: delta\ndata:\n\ndata\n\ndata:  x\n\n");
    assert_eq!(events.len(), 3);
    assert_eq!(events[0].event_type, "delta");
    assert_eq!(events[0].data, "");
    assert_eq!(events[1].event_type, "message");
    assert_eq!(events[2].data, " x");
}

#[test]
fn ids_persist_reset_and_ignore_nul_while_retry_is_only_metadata() {
    let (events, decoder) = decode(b"id: one\nretry: 005\n\ndata: a\n\nid: bad\0id\ndata: b\n\nid\ndata: c\n\nretry: -1\nretry: \nretry: 999999999999999999999999999\n");
    assert_eq!(
        events
            .iter()
            .map(|event| event.last_event_id.as_str())
            .collect::<Vec<_>>(),
        ["one", "one", ""]
    );
    assert_eq!(decoder.retry_millis(), Some(5));
}

#[test]
fn bom_is_removed_once_only_at_start() {
    let (events, _) = decode("\u{feff}\u{feff}data: ignored\n\ndata: \u{feff}kept\n\n".as_bytes());
    assert_eq!(events.len(), 1);
    assert_eq!(events[0].data, "\u{feff}kept");
}

#[test]
fn eof_applies_the_same_single_initial_bom_rule_as_a_line_break() {
    for tail in ["\u{feff}", "\u{feff}:上线", ":ping"] {
        let (events, mut decoder) = decode(tail.as_bytes());
        assert!(events.is_empty());
        assert_eq!(decoder.finish(), Ok(SseEnd::AtBoundary), "{tail}");
    }
    for tail in [
        "\u{feff}data: unfinished",
        "\u{feff}\u{feff}:notice",
        "\n\u{feff}:later",
    ] {
        let (_, mut decoder) = decode(tail.as_bytes());
        assert_eq!(decoder.finish(), Ok(SseEnd::IncompleteEvent), "{tail}");
    }
    for cut in [1, 2] {
        let (_, mut decoder) = decode(&"\u{feff}".as_bytes()[..cut]);
        assert_eq!(decoder.finish(), Err(SseError::InvalidUtf8));
    }
}

#[test]
fn closed_stream_releases_payload_storage_and_preserves_retry_advice() {
    let wire = format!(
        "retry: 1234\nid: saved\nevent: delta\ndata: {}\ndata: tail",
        "x".repeat(512 * 1024)
    );
    for error in [false, true] {
        let (_, mut decoder) = decode(wire.as_bytes());
        if error {
            decoder.push(0xff).unwrap();
            assert_eq!(decoder.push(b'\n'), Err(SseError::InvalidUtf8));
        } else {
            assert_eq!(decoder.finish(), Ok(SseEnd::IncompleteEvent));
        }
        assert_eq!(decoder.retry_millis(), Some(1234));
        assert_eq!(decoder.buffered_bytes(), 0);
        assert_eq!(
            decoder.line.capacity()
                + decoder.data.capacity()
                + decoder.event_type.capacity()
                + decoder.last_event_id.capacity(),
            0
        );
        assert_eq!(decoder.finish(), Err(SseError::Closed));
    }
}

#[test]
fn eof_never_dispatches_an_unclosed_event() {
    for bytes in [
        b"data: partial".as_slice(),
        b"data: partial\n",
        b"event: delta\n",
    ] {
        let (events, mut decoder) = decode(bytes);
        assert!(events.is_empty());
        assert_eq!(decoder.finish(), Ok(SseEnd::IncompleteEvent));
        assert_eq!(decoder.push(b'\n'), Err(SseError::Closed));
    }
    let (_, mut decoder) = decode(b":keepalive");
    assert_eq!(decoder.finish(), Ok(SseEnd::AtBoundary));
}

#[test]
fn invalid_utf8_poisoning_and_truncated_utf8_are_visible() {
    let mut decoder = SseDecoder::new();
    assert_eq!(decoder.push(255), Ok(None));
    assert_eq!(decoder.push(b'\n'), Err(SseError::InvalidUtf8));
    assert_eq!(decoder.push(b'a'), Err(SseError::Closed));
    let (_, mut decoder) = decode(&[0xe4, 0xb8]);
    assert_eq!(decoder.finish(), Err(SseError::InvalidUtf8));
}

#[test]
fn limits_cover_comments_lines_data_type_and_persistent_identity() {
    let mut decoder = SseDecoder::new();
    for _ in 0..MAX_BUFFER_BYTES {
        decoder.push(b'x').unwrap();
    }
    assert_eq!(decoder.push(b'x'), Err(SseError::BufferLimit));
    assert_eq!(decoder.finish(), Err(SseError::Closed));
    let (_, mut decoder) = decode(format!("id: {}\n", "x".repeat(MAX_ID_BYTES)).as_bytes());
    assert_eq!(decoder.finish(), Ok(SseEnd::IncompleteEvent));
    let mut decoder = SseDecoder::new();
    for byte in format!("id: {}", "x".repeat(MAX_ID_BYTES + 1)).bytes() {
        decoder.push(byte).unwrap();
    }
    assert_eq!(decoder.push(b'\n'), Err(SseError::IdentityLimit));
    let (_, mut decoder) =
        decode(format!("event: {}\n", "x".repeat(MAX_BUFFER_BYTES / 2)).as_bytes());
    for byte in format!("data: {}", "y".repeat(MAX_BUFFER_BYTES / 2)).bytes() {
        if decoder.push(byte).is_err() {
            assert!(decoder.closed);
            return;
        }
    }
    panic!("combined limit not enforced");
}

#[test]
fn short_lines_reuse_scratch_space_without_pinning_a_large_field() {
    let mut decoder = SseDecoder::new();
    for byte in b":warmup...\n" {
        decoder.push(*byte).unwrap();
    }
    let storage = decoder.line.as_ptr();
    let capacity = decoder.line.capacity();
    assert!(capacity >= 10);
    for _ in 0..10_000 {
        for byte in b":ping\nid: x\ndata: y\n\n" {
            if let Some(event) = decoder.push(*byte).unwrap() {
                assert_eq!(event.data, "y");
                assert_eq!(event.last_event_id, "x");
            }
        }
        assert_eq!(decoder.line.as_ptr(), storage);
        assert_eq!(decoder.line.capacity(), capacity);
    }
    for byte in format!("event: {}\n\n", "x".repeat(MAX_BUFFER_BYTES / 2)).bytes() {
        assert!(decoder.push(byte).unwrap().is_none());
    }
    assert_eq!(decoder.line.capacity(), 0);
    assert_eq!(decoder.event_type.capacity(), 0);
}

#[test]
fn many_events_do_not_accumulate_reply_or_reuse_event_type() {
    let mut decoder = SseDecoder::new();
    for _ in 0..10000 {
        let mut found = None;
        for byte in b"data: x\r\n\r\n" {
            found = decoder.push(*byte).unwrap().or(found);
        }
        assert_eq!(found.unwrap().data, "x");
        assert_eq!(decoder.buffered_bytes(), 0);
    }
    assert_eq!(decoder.finish(), Ok(SseEnd::AtBoundary));
}
