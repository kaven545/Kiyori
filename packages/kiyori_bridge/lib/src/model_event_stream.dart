import 'dart:typed_data';

import 'generated/api.dart';

import 'generated/api.dart' as api;

final class ModelStreamTruncatedException implements Exception {
  const ModelStreamTruncatedException();
  @override
  String toString() => 'SSE_INCOMPLETE_EVENT_AT_EOF';
}

final class ModelEventValue {
  const ModelEventValue({
    required this.eventType,
    required this.data,
    required this.lastEventId,
  });

  final String eventType;
  final String data;
  final String lastEventId;

  factory ModelEventValue.fromGenerated(api.ModelStreamEvent value) =>
      ModelEventValue(
        eventType: value.eventType,
        data: value.data,
        lastEventId: value.lastEventId,
      );
}

final class ModelEventBatchValue {
  const ModelEventBatchValue({
    required this.events,
    required this.suggestedRetryMillis,
  });

  final List<ModelEventValue> events;
  final BigInt? suggestedRetryMillis;

  factory ModelEventBatchValue.fromGenerated(api.ModelStreamBatch value) =>
      ModelEventBatchValue(
        events: List.unmodifiable(
          value.events.map(ModelEventValue.fromGenerated),
        ),
        suggestedRetryMillis: value.suggestedRetryMillis,
      );
}

/// Typed owner for one incremental SSE decoder. It only owns parser lifetime;
/// the HTTP stream, request cancellation, provider state and persistence stay
/// with the host execution owner.
final class ModelEventStreamPort {
  ModelEventStreamPort({this.clientProtocolVersion = 1})
    : _decoder = api.ModelEventStreamDecoder(
        clientProtocolVersion: clientProtocolVersion,
      );

  final int clientProtocolVersion;
  final api.ModelEventStreamDecoder _decoder;

  Future<ModelEventBatchValue> feed(List<int> bytes) async =>
      ModelEventBatchValue.fromGenerated(await _decoder.feed(bytes: bytes));

  Future<bool> finish() => _decoder.finish();

  void dispose() => _decoder.dispose();
}

/// 完整消费工具流后返回整组候选；尾部错误也不能执行先前候选。
/// 宿主仍需验证权限、操作身份和执行账本，候选不是实际工具结果。
Future<List<ModelToolCall>> decodeResponsesToolGroup(
  Stream<ModelStreamBatch> input,
) async {
  List<ModelToolCall>? candidate;
  await for (final update in decodeResponsesStream(input)) {
    if (update.completedTools != null) candidate = update.completedTools;
  }
  if (candidate == null) throw StateError('RESPONSES_TOOL_TERMINAL_MISSING');
  return List<ModelToolCall>.unmodifiable(candidate);
}

/// 正文、思考与工具共用一个 Rust decoder；终态候选在传输流尾确认后才发布。
/// 普通增量只投影已观察片段，取消或尾部失败不能把半条响应标成成功。
Stream<ModelResponseUpdate> decodeResponsesStream(
  Stream<ModelStreamBatch> input,
) async* {
  final decoder = ResponsesStreamDecoder(clientProtocolVersion: 1);
  ModelResponseUpdate? terminal;
  try {
    await for (final batch in input) {
      for (final event in batch.events) {
        final update = await decoder.observe(data: event.data);
        if (update == null) continue;
        if (update.completedTools != null) {
          terminal = update;
        } else {
          yield update;
        }
      }
    }
    await decoder.finish();
    if (terminal == null) throw StateError('RESPONSES_TOOL_TERMINAL_MISSING');
    yield terminal;
  } finally {
    decoder.dispose();
  }
}

/// 网络流的纯 framing 消费者；每批 await 原生解析，用 Stream 背压避免平行写同一 decoder。
/// 流结束仅表示传输帧闭合；provider 必须另验明确生成终态，retry 建议不授权重发请求。
Stream<ModelStreamBatch> decodeModelEventStream(
  Stream<List<int>> input,
) async* {
  final decoder = ModelEventStreamDecoder(clientProtocolVersion: 1);
  BigInt? previousRetry;
  try {
    await for (final chunk in input) {
      for (var offset = 0; offset < chunk.length; offset += 4096) {
        final end = (offset + 4096).clamp(0, chunk.length);
        // 4 KiB 至多 683 个最小 data 事件，严格低于 FFI 的 1024 输出上限。
        final bytes = chunk is Uint8List
            ? Uint8List.sublistView(chunk, offset, end)
            : chunk.sublist(offset, end);
        final batch = await decoder.feed(bytes: bytes);
        final retryChanged = batch.suggestedRetryMillis != previousRetry;
        previousRetry = batch.suggestedRetryMillis;
        if (batch.events.isNotEmpty || retryChanged) {
          yield batch;
        }
      }
    }
    if (!await decoder.finish()) {
      throw const ModelStreamTruncatedException();
    }
  } finally {
    // async* 取消同样在这里释放不透明引用；不关闭调用者的模型执行 owner。
    decoder.dispose();
  }
}
