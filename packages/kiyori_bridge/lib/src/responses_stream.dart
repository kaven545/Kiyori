import 'generated/api.dart' as api;

/// Cache metric state projected out of the generated FRB enum.
enum ResponsesCacheMetricValue { notReported, reported, invalid }

final class ResponsesToolCallValue {
  const ResponsesToolCallValue({
    required this.outputIndex,
    required this.callId,
    required this.name,
    required this.arguments,
  });

  final int outputIndex;
  final String callId;
  final String name;
  final String arguments;

  factory ResponsesToolCallValue.fromGenerated(api.ModelToolCall value) =>
      ResponsesToolCallValue(
        outputIndex: value.outputIndex,
        callId: value.callId,
        name: value.name,
        arguments: value.arguments,
      );
}

final class ResponsesUsageValue {
  const ResponsesUsageValue({
    required this.totalInputTokens,
    required this.actualInputTokens,
    required this.cachedInputTokens,
    required this.cacheWriteTokens,
    required this.outputTokens,
    required this.reasoningTokens,
    required this.cacheMetricState,
    required this.outputTokensReported,
    required this.reasoningTokensReported,
    required this.cacheWriteTokensReported,
  });

  final int totalInputTokens;
  final int actualInputTokens;
  final int cachedInputTokens;
  final int cacheWriteTokens;
  final int outputTokens;
  final int reasoningTokens;
  final ResponsesCacheMetricValue cacheMetricState;
  final bool outputTokensReported;
  final bool reasoningTokensReported;
  final bool cacheWriteTokensReported;

  factory ResponsesUsageValue.fromGenerated(
    api.ModelUsageCounts value,
  ) => ResponsesUsageValue(
    totalInputTokens: value.totalInputTokens,
    actualInputTokens: value.actualInputTokens,
    cachedInputTokens: value.cachedInputTokens,
    cacheWriteTokens: value.cacheWriteTokens,
    outputTokens: value.outputTokens,
    reasoningTokens: value.reasoningTokens,
    cacheMetricState: switch (value.cacheMetricState) {
      api.ModelCacheMetricState.notReported =>
        ResponsesCacheMetricValue.notReported,
      api.ModelCacheMetricState.reported => ResponsesCacheMetricValue.reported,
      api.ModelCacheMetricState.invalid => ResponsesCacheMetricValue.invalid,
    },
    outputTokensReported: value.outputTokensReported,
    reasoningTokensReported: value.reasoningTokensReported,
    cacheWriteTokensReported: value.cacheWriteTokensReported,
  );
}

final class ResponsesUpdateValue {
  const ResponsesUpdateValue({
    required this.responseId,
    required this.sequenceNumber,
    required this.textDelta,
    required this.reasoningDelta,
    required this.reasoningObserved,
    required this.reasoningItemsJson,
    required this.usage,
    required this.completedTools,
  });

  final String responseId;
  final BigInt sequenceNumber;
  final String textDelta;
  final String reasoningDelta;
  final bool reasoningObserved;
  final List<String> reasoningItemsJson;
  final ResponsesUsageValue? usage;
  final List<ResponsesToolCallValue>? completedTools;

  factory ResponsesUpdateValue.fromGenerated(api.ModelResponseUpdate value) =>
      ResponsesUpdateValue(
        responseId: value.responseId,
        sequenceNumber: value.sequenceNumber,
        textDelta: value.textDelta,
        reasoningDelta: value.reasoningDelta,
        reasoningObserved: value.reasoningObserved,
        reasoningItemsJson: List.unmodifiable(value.reasoningItemsJson),
        usage: value.usage == null
            ? null
            : ResponsesUsageValue.fromGenerated(value.usage!),
        completedTools: value.completedTools == null
            ? null
            : List.unmodifiable(
                value.completedTools!.map(ResponsesToolCallValue.fromGenerated),
              ),
      );
}

/// Typed projection port for one Responses stream decoder.
///
/// The port owns only the Rust parser lifetime. HTTP, request cancellation,
/// provider state, persistence, authorization, and tool execution remain with
/// the host owner. A completed tool list is still only a candidate.
final class ResponsesStreamPort {
  ResponsesStreamPort({this.clientProtocolVersion = 1})
    : _decoder = api.ResponsesStreamDecoder(
        clientProtocolVersion: clientProtocolVersion,
      );

  final int clientProtocolVersion;
  final api.ResponsesStreamDecoder _decoder;

  Future<ResponsesUpdateValue?> observe(String data) async {
    final update = await _decoder.observe(data: data);
    return update == null ? null : ResponsesUpdateValue.fromGenerated(update);
  }

  Future<void> finish() => _decoder.finish();

  void dispose() => _decoder.dispose();
}

/// Typed projection port for the stricter tool-only stream decoder.
///
/// The returned calls are candidates and must still pass the host permission
/// and execution ledger before any handler can run.
final class ResponsesToolStreamPort {
  ResponsesToolStreamPort({this.clientProtocolVersion = 1})
    : _decoder = api.ResponsesToolStreamDecoder(
        clientProtocolVersion: clientProtocolVersion,
      );

  final int clientProtocolVersion;
  final api.ResponsesToolStreamDecoder _decoder;

  Future<List<ResponsesToolCallValue>?> observe(String data) async {
    final calls = await _decoder.observe(data: data);
    return calls == null
        ? null
        : List.unmodifiable(calls.map(ResponsesToolCallValue.fromGenerated));
  }

  Future<void> finish() => _decoder.finish();

  void dispose() => _decoder.dispose();
}
