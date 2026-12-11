//! 记忆插件的纯算法。只接收文本或已验权空间的数字快照，不读取配置、数据库或网络。
use serde_json::{Value, json};
use std::collections::{BTreeMap, BTreeSet};

pub const MAX_DOCUMENT_UNITS: usize = 2_000_000;
pub const CHUNK_UNITS: usize = 1800;
pub const CHUNK_OVERLAP: usize = 160;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ChunkSpan {
    pub start: usize,
    pub end: usize,
}

/// 偏移使用 UTF-16 单元，Android Kotlin 可直接切片；绝不按 UTF-8 字节切正文。
pub fn plan_document(text: &str) -> Result<Vec<ChunkSpan>, &'static str> {
    if text.trim().is_empty() {
        return Err("MEMORY_DOCUMENT_EMPTY");
    }
    // 保留一个窗口及其未消费的尾部。start 是已消耗单元数，重叠部分不能重复计入总量。
    let mut input = text.encode_utf16().peekable();
    let mut units = Vec::with_capacity(CHUNK_UNITS.min(text.len()));
    let mut spans = Vec::new();
    let mut start = 0;
    loop {
        units.extend(input.by_ref().take(CHUNK_UNITS - units.len()));
        let more = input.peek().is_some();
        if start + units.len() > MAX_DOCUMENT_UNITS
            || (more && start + units.len() == MAX_DOCUMENT_UNITS)
        {
            return Err("MEMORY_DOCUMENT_LIMIT");
        }
        let mut end = units.len();
        if more {
            if let Some(boundary) = (CHUNK_UNITS / 2..end)
                .rev()
                .find(|&index| matches!(units[index], 10 | 0x3002 | 0xff01 | 0xff1f | 46 | 33 | 63))
            {
                end = boundary + 1;
            }
            if (0xd800..=0xdbff).contains(&units[end - 1]) {
                end -= 1;
            }
        }
        // 零分配校验 UTF-16 合法性并检测非空白字符，替代逐块 String::from_utf16 临时分配。
        let mut has_non_whitespace = false;
        for decoded in char::decode_utf16(units[..end].iter().copied()) {
            let ch = decoded.map_err(|_| "MEMORY_INVALID_UTF16")?;
            if !ch.is_whitespace() {
                has_non_whitespace = true;
            }
        }
        if has_non_whitespace {
            spans.push(ChunkSpan {
                start,
                end: start + end,
            });
        }
        if !more {
            break;
        }
        let mut advance = end - CHUNK_OVERLAP;
        if (0xdc00..=0xdfff).contains(&units[advance]) {
            advance += 1;
        }
        start += advance;
        units.drain(..advance);
    }
    Ok(spans)
}

pub fn plan_document_json(text: &str) -> Result<String, &'static str> {
    serde_json::to_string(
        &plan_document(text)?
            .into_iter()
            .map(|span| [span.start, span.end])
            .collect::<Vec<_>>(),
    )
    .map_err(|_| "MEMORY_DOCUMENT_SERIALIZATION")
}

#[derive(Debug, Clone, Copy)]
pub struct Score {
    pub id: i64,
    pub score: f64,
}

#[derive(Debug, Clone, Copy)]
pub struct Edge {
    pub source: i64,
    pub target: i64,
    pub weight: f64,
}

#[derive(Debug, PartialEq)]
pub struct GraphProjection {
    pub seeds: Vec<i64>,
    pub boosts: BTreeMap<i64, f64>,
    pub traversed: usize,
}

/// 仅传播查询本身选出的十个种子分数。不能读取本轮已传播的分数，
/// 否则环与遍历顺序会放大结果；目标也必须在同一类型/目录/时间/归档范围内。
pub fn expand_graph(
    scope: &BTreeSet<i64>,
    scores: &[Score],
    edges: &[Edge],
    edge_weight: f64,
) -> Result<GraphProjection, &'static str> {
    if !edge_weight.is_finite() || edge_weight < 0.0 {
        return Err("MEMORY_GRAPH_INVALID_WEIGHT");
    }
    let mut ranked: Vec<Score> = Vec::with_capacity(11);
    let mut seen = BTreeSet::new();
    for score in scores {
        if score.id <= 0 || !score.score.is_finite() || !seen.insert(score.id) {
            return Err("MEMORY_GRAPH_INVALID_SCORE");
        }
        if edge_weight > 0.0 && scope.contains(&score.id) {
            // 只保留十个冻结种子；全量排序在大记忆库中会复制所有候选且增加 O(n log n) 工作。
            let position = ranked.partition_point(|previous| {
                previous
                    .score
                    .total_cmp(&score.score)
                    .reverse()
                    .then(previous.id.cmp(&score.id))
                    .is_lt()
            });
            if position < 10 {
                ranked.insert(position, *score);
                ranked.truncate(10);
            }
        }
    }
    let seeds = ranked.iter().map(|score| score.id).collect();
    let seed_scores: BTreeMap<_, _> = ranked.iter().map(|score| (score.id, score.score)).collect();
    // 排序后求和使输入关系顺序不影响浮点累加；双向关系由宿主显式投影。
    let mut ordered = Vec::new();
    for edge in edges {
        // 无效输入即使不参与扩展也必须报错；过滤不能掩盖损坏关系。
        if !edge.weight.is_finite() || edge.weight < 0.0 || edge.weight > 1.0 {
            return Err("MEMORY_GRAPH_INVALID_EDGE");
        }
        if edge.source != edge.target
            && scope.contains(&edge.target)
            && seed_scores.contains_key(&edge.source)
        {
            ordered.push(*edge);
        }
    }
    ordered.sort_by(|a, b| {
        a.source
            .cmp(&b.source)
            .then(a.target.cmp(&b.target))
            .then(a.weight.total_cmp(&b.weight))
    });
    let mut boosts = BTreeMap::new();
    let mut traversed = 0;
    for edge in ordered {
        if let Some(score) = seed_scores.get(&edge.source) {
            let boost = score * edge.weight * edge_weight + 0.03 * edge_weight;
            let total = boosts.entry(edge.target).or_insert(0.0);
            *total += boost;
            if !total.is_finite() {
                return Err("MEMORY_GRAPH_SCORE_OVERFLOW");
            }
            traversed += 1;
        }
    }
    Ok(GraphProjection {
        seeds,
        boosts,
        traversed,
    })
}

/// 共享 JSON 边界版本独立于产品版本；失败仅返回稳定错误码，不包含用户正文。
pub fn graph_projection_json(source: &str) -> Result<String, &'static str> {
    let input: Value = serde_json::from_str(source).map_err(|_| "MEMORY_GRAPH_INVALID_REQUEST")?;
    if input["version"].as_u64() != Some(1) {
        return Err("MEMORY_GRAPH_PROTOCOL_MISMATCH");
    }
    let array = |key: &str| input[key].as_array().ok_or("MEMORY_GRAPH_INVALID_REQUEST");
    let scope: BTreeSet<i64> = array("scope")?
        .iter()
        .map(|id| {
            id.as_i64()
                .filter(|id| *id > 0)
                .ok_or("MEMORY_GRAPH_INVALID_ID")
        })
        .collect::<Result<_, _>>()?;
    let id = |row: &Value, key: &str| {
        row[key]
            .as_i64()
            .filter(|id| *id > 0)
            .ok_or("MEMORY_GRAPH_INVALID_ID")
    };
    let number = |row: &Value, key: &str| {
        row[key]
            .as_f64()
            .filter(|value| value.is_finite())
            .ok_or("MEMORY_GRAPH_INVALID_NUMBER")
    };
    let scores = array("scores")?
        .iter()
        .map(|row| {
            Ok(Score {
                id: id(row, "id")?,
                score: number(row, "score")?,
            })
        })
        .collect::<Result<Vec<_>, &str>>()?;
    let edges = array("edges")?
        .iter()
        .map(|row| {
            Ok(Edge {
                source: id(row, "source")?,
                target: id(row, "target")?,
                weight: number(row, "weight")?,
            })
        })
        .collect::<Result<Vec<_>, &str>>()?;
    let result = expand_graph(&scope, &scores, &edges, number(&input, "edgeWeight")?)?;
    Ok(json!({"seedIds":result.seeds, "boosts":result.boosts.iter().map(|(id, score)| json!({"id":id,"score":score})).collect::<Vec<_>>(), "traversed":result.traversed}).to_string())
}

#[cfg(test)]
mod tests {
    use super::*;

    // 独立的整篇 UTF-16 参考实现，用于锁定窗口移动、标点回看和重叠起点。
    fn reference_spans(text: &str) -> Vec<ChunkSpan> {
        let units: Vec<_> = text.encode_utf16().collect();
        let mut spans = Vec::new();
        let mut start = 0;
        while start < units.len() {
            let mut end = (start + CHUNK_UNITS).min(units.len());
            if end < units.len() {
                let punctuation = "\n。！？.!?".encode_utf16().collect::<Vec<_>>();
                if let Some(pos) = (start + CHUNK_UNITS / 2..end)
                    .rev()
                    .find(|&i| punctuation.contains(&units[i]))
                {
                    end = pos + 1;
                }
                if (0xd800..=0xdbff).contains(&units[end - 1]) {
                    end -= 1;
                }
            }
            if !String::from_utf16(&units[start..end])
                .unwrap()
                .trim()
                .is_empty()
            {
                spans.push(ChunkSpan { start, end });
            }
            if end == units.len() {
                break;
            }
            start = end - CHUNK_OVERLAP;
            if (0xdc00..=0xdfff).contains(&units[start]) {
                start += 1;
            }
        }
        spans
    }

    #[test]
    fn windowed_chunks_match_whole_document_at_every_kind_of_cut() {
        for pivot in [
            CHUNK_UNITS / 2,
            CHUNK_UNITS - CHUNK_OVERLAP,
            CHUNK_UNITS,
            CHUNK_UNITS * 2,
        ] {
            for offset in pivot - 2..=pivot + 2 {
                for token in ["😀", "。", "!", "？", "\n", "\r\n", "\u{3000}"] {
                    let text = format!(
                        "{}{token}{}{}{}",
                        "中".repeat(offset),
                        " ".repeat(2000),
                        "x😀。".repeat(717),
                        "z".repeat(2000)
                    );
                    let expected = reference_spans(&text);
                    assert_eq!(plan_document(&text).unwrap(), expected);
                    let wire: Vec<[usize; 2]> =
                        serde_json::from_str(&plan_document_json(&text).unwrap()).unwrap();
                    assert_eq!(
                        wire,
                        expected
                            .iter()
                            .map(|s| [s.start, s.end])
                            .collect::<Vec<_>>()
                    );
                }
            }
        }
    }

    #[test]
    fn exact_document_limit_counts_overlaps_once_and_rejects_one_extra_unit() {
        let mut text = "😀。".repeat(MAX_DOCUMENT_UNITS / 3);
        text.push_str(&"z".repeat(MAX_DOCUMENT_UNITS % 3));
        assert_eq!(
            plan_document(&text).unwrap().last().unwrap().end,
            MAX_DOCUMENT_UNITS
        );
        text.push('x');
        assert_eq!(plan_document(&text), Err("MEMORY_DOCUMENT_LIMIT"));
    }

    #[test]
    fn document_roundtrip_is_bounded_and_deterministic() {
        for text in [
            "abc中文".repeat(4000),
            "😀".repeat(4000),
            "段落。\n".repeat(3000),
        ] {
            let spans = plan_document(&text).unwrap();
            let units: Vec<_> = text.encode_utf16().collect();
            assert_eq!(spans, plan_document(&text).unwrap());
            let mut end = 0;
            let mut restored = Vec::new();
            for span in spans {
                assert!(span.end - span.start <= CHUNK_UNITS);
                assert!(span.start <= end);
                assert!(String::from_utf16(&units[span.start..span.end]).is_ok());
                restored.extend_from_slice(&units[end..span.end]);
                end = span.end;
            }
            assert_eq!(restored, units);
        }
    }

    #[test]
    fn empty_and_oversized_documents_are_rejected() {
        assert_eq!(plan_document(" \n "), Err("MEMORY_DOCUMENT_EMPTY"));
        assert_eq!(
            plan_document(&"😀".repeat(1_000_001)),
            Err("MEMORY_DOCUMENT_LIMIT")
        );
    }

    #[test]
    fn graph_uses_frozen_seeds_and_preserves_scope() {
        let scores = [Score { id: 1, score: 1.0 }, Score { id: 2, score: 0.5 }];
        let mut edges = vec![
            Edge {
                source: 1,
                target: 2,
                weight: 1.0,
            },
            Edge {
                source: 2,
                target: 1,
                weight: 1.0,
            },
            Edge {
                source: 1,
                target: 3,
                weight: 1.0,
            },
        ];
        let scope = BTreeSet::from([1, 2]);
        let result = expand_graph(&scope, &scores, &edges, 1.0).unwrap();
        assert_eq!(result.boosts, BTreeMap::from([(1, 0.53), (2, 1.03)]));
        assert_eq!(result.traversed, 2);
        edges.reverse();
        assert_eq!(result, expand_graph(&scope, &scores, &edges, 1.0).unwrap());
    }

    #[test]
    fn ties_use_stable_ids_and_only_ten_seeds_expand() {
        let scores: Vec<_> = (1..=12).rev().map(|id| Score { id, score: 1.0 }).collect();
        let scope = (1..=12).collect();
        let result = expand_graph(&scope, &scores, &[], 1.0).unwrap();
        assert_eq!(result.seeds, (1..=10).collect::<Vec<_>>());
        assert!(
            expand_graph(&scope, &scores, &[], 0.0)
                .unwrap()
                .seeds
                .is_empty()
        );
    }

    #[test]
    fn bounded_seeds_and_filtered_edges_match_full_sort_reference() {
        let scope: BTreeSet<_> = (1..=3000).collect();
        let scores: Vec<_> = (1..=4000)
            .rev()
            .map(|id| Score {
                id,
                score: match id % 23 {
                    0 => -0.0,
                    1 => 0.0,
                    _ => ((id * 37) % 101) as f64 / 17.0 - 1.0,
                },
            })
            .collect();
        let edges: Vec<_> = (1..=4000)
            .rev()
            .flat_map(|id| {
                [
                    Edge {
                        source: id,
                        target: id % 3000 + 1,
                        weight: (id % 9) as f64 / 8.0,
                    },
                    Edge {
                        source: id,
                        target: id,
                        weight: 1.0,
                    },
                    Edge {
                        source: id,
                        target: 4001,
                        weight: 0.5,
                    },
                ]
            })
            .collect();
        for weight in [0.0, 0.3, 1.0] {
            // 独立保留原全量排序语义，验证剪枝前后的种子及浮点累加结果逐位一致。
            let mut ranked: Vec<_> = scores.iter().filter(|s| scope.contains(&s.id)).collect();
            ranked.sort_by(|a, b| b.score.total_cmp(&a.score).then(a.id.cmp(&b.id)));
            ranked.truncate(if weight > 0.0 { 10 } else { 0 });
            let mut ordered = edges.clone();
            ordered.sort_by(|a, b| {
                a.source
                    .cmp(&b.source)
                    .then(a.target.cmp(&b.target))
                    .then(a.weight.total_cmp(&b.weight))
            });
            let mut expected = GraphProjection {
                seeds: ranked.iter().map(|s| s.id).collect(),
                boosts: BTreeMap::new(),
                traversed: 0,
            };
            for edge in ordered {
                if edge.source == edge.target || !scope.contains(&edge.target) {
                    continue;
                }
                if let Some(seed) = ranked.iter().find(|s| s.id == edge.source) {
                    *expected.boosts.entry(edge.target).or_insert(0.0) +=
                        seed.score * edge.weight * weight + 0.03 * weight;
                    expected.traversed += 1;
                }
            }
            let result = expand_graph(&scope, &scores, &edges, weight).unwrap();
            assert_eq!(result, expected);
            let mut reversed = edges.clone();
            reversed.reverse();
            assert_eq!(
                result,
                expand_graph(&scope, &scores, &reversed, weight).unwrap()
            );
        }
    }

    #[test]
    fn pruned_scores_and_edges_still_reject_corruption() {
        let scope = BTreeSet::from([1]);
        for weight in [0.0, 1.0] {
            assert_eq!(
                expand_graph(&scope, &[Score { id: 2, score: 0.0 }; 2], &[], weight),
                Err("MEMORY_GRAPH_INVALID_SCORE")
            );
            assert_eq!(
                expand_graph(
                    &scope,
                    &[],
                    &[Edge {
                        source: 99,
                        target: 99,
                        weight: f64::NAN
                    }],
                    weight
                ),
                Err("MEMORY_GRAPH_INVALID_EDGE")
            );
        }
    }

    #[test]
    fn invalid_numbers_duplicates_and_protocol_are_visible_errors() {
        let scope = BTreeSet::from([1]);
        assert!(
            expand_graph(
                &scope,
                &[Score {
                    id: 1,
                    score: f64::NAN
                }],
                &[],
                1.0
            )
            .is_err()
        );
        assert!(expand_graph(&scope, &[Score { id: 1, score: 1.0 }; 2], &[], 1.0).is_err());
        assert!(expand_graph(&scope, &[], &[], f64::INFINITY).is_err());
        assert!(graph_projection_json(r#"{"version":2}"#).is_err());
    }
}
