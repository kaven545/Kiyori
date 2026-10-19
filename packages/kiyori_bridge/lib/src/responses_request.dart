import 'generated/api.dart' as api;

enum ResponsesProviderContract {
  openAi,
  compatible;

  api.ModelProviderContract get generated => switch (this) {
    ResponsesProviderContract.openAi => api.ModelProviderContract.openAi,
    ResponsesProviderContract.compatible =>
      api.ModelProviderContract.compatible,
  };
}

/// 编译意图只描述请求合同；API key、HTTP client、Room 和会话状态均由宿主持有。
final class ResponsesRequestIntent {
  const ResponsesRequestIntent({
    required this.providerContract,
    required this.deepseekIdentity,
    required this.model,
    required this.endpoint,
    required this.enableThinking,
    required this.thinkingQualityLevel,
    required this.stream,
    required this.toolCallEnabled,
  });

  final ResponsesProviderContract providerContract;
  final bool deepseekIdentity;
  final String model;
  final String endpoint;
  final bool enableThinking;
  final int thinkingQualityLevel;
  final bool stream;
  final bool toolCallEnabled;

  api.ResponsesRequestConfiguration toGenerated() =>
      api.ResponsesRequestConfiguration(
        providerContract: providerContract.generated,
        deepseekIdentity: deepseekIdentity,
        model: model,
        endpoint: endpoint,
        enableThinking: enableThinking,
        thinkingQualityLevel: thinkingQualityLevel,
        stream: stream,
        toolCallEnabled: toolCallEnabled,
      );
}

final class ResponsesRequestCapabilities {
  const ResponsesRequestCapabilities({
    required this.profileId,
    required this.modelFamily,
    required this.officialEndpoint,
    required this.plainReasoningReplay,
    required this.qualityMapping,
    required this.supportsDisabledThinking,
    required this.autoSummary,
    required this.encryptedReasoning,
    required this.backgroundSequenceResume,
    required this.promptCacheNamespace,
    required this.strictToolSchemas,
    required this.toolSearch,
  });

  final String profileId;
  final String modelFamily;
  final bool officialEndpoint;
  final bool plainReasoningReplay;
  final List<String> qualityMapping;
  final bool supportsDisabledThinking;
  final bool autoSummary;
  final bool encryptedReasoning;
  final bool backgroundSequenceResume;
  final String? promptCacheNamespace;
  final bool strictToolSchemas;
  final bool toolSearch;

  factory ResponsesRequestCapabilities.fromGenerated(
    api.ModelRequestCapabilities value,
  ) => ResponsesRequestCapabilities(
    profileId: value.profileId,
    modelFamily: value.modelFamily,
    officialEndpoint: value.officialEndpoint,
    plainReasoningReplay: value.plainReasoningReplay,
    qualityMapping: List.unmodifiable(value.qualityMapping),
    supportsDisabledThinking: value.supportsDisabledThinking,
    autoSummary: value.autoSummary,
    encryptedReasoning: value.encryptedReasoning,
    backgroundSequenceResume: value.backgroundSequenceResume,
    promptCacheNamespace: value.promptCacheNamespace,
    strictToolSchemas: value.strictToolSchemas,
    toolSearch: value.toolSearch,
  );
}

final class ResponsesRequestPlan {
  const ResponsesRequestPlan({
    required this.requestJson,
    required this.capabilities,
    required this.deferredFunctionCount,
    required this.toolSearchAdded,
  });

  final String requestJson;
  final ResponsesRequestCapabilities capabilities;
  final int deferredFunctionCount;
  final bool toolSearchAdded;

  factory ResponsesRequestPlan.fromGenerated(
    api.ModelRequestCompilation value,
  ) {
    if (value.requestJson.isEmpty || value.deferredFunctionCount < 0) {
      throw const FormatException('Invalid Responses request compilation');
    }
    return ResponsesRequestPlan(
      requestJson: value.requestJson,
      capabilities: ResponsesRequestCapabilities.fromGenerated(
        value.capabilities,
      ),
      deferredFunctionCount: value.deferredFunctionCount,
      toolSearchAdded: value.toolSearchAdded,
    );
  }
}

typedef ResponsesRequestCoordinate =
    Future<api.ModelRequestCompilation> Function({
      required int clientProtocolVersion,
      required String chatRequestJson,
      required api.ResponsesRequestConfiguration configuration,
    });

/// Flutter 侧的 Responses 编译端口；Rust 仍是 provider/profile/工具发现唯一规则 owner。
final class ResponsesRequestPort {
  ResponsesRequestPort({
    ResponsesRequestCoordinate? coordinate,
    this.clientProtocolVersion = 1,
  }) : _coordinate = coordinate ?? api.compileModelResponsesRequest;

  final ResponsesRequestCoordinate _coordinate;
  final int clientProtocolVersion;

  Future<ResponsesRequestPlan> compile({
    required String chatRequestJson,
    required ResponsesRequestIntent intent,
  }) async => ResponsesRequestPlan.fromGenerated(
    await _coordinate(
      clientProtocolVersion: clientProtocolVersion,
      chatRequestJson: chatRequestJson,
      configuration: intent.toGenerated(),
    ),
  );
}
