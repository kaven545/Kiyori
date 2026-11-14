import 'dart:convert';
import 'dart:io';

import 'package:material_ui/material_ui.dart';
import 'package:kiyori_bridge/kiyori_bridge.dart';

import 'committed_responses_checks.dart';
import 'usage_projection_checks.dart';

/// 显式测试 entrypoint：在真实 Windows Flutter engine 首帧之后验证真实 FFI。
/// 只写构建入口指定的公开探针报告，不访问用户数据库或配置。
void main() {
  WidgetsFlutterBinding.ensureInitialized();
  const reportPath = String.fromEnvironment('KIYORI_PROBE_REPORT');
  if (reportPath.isEmpty)
    throw StateError('Explicit probe report path required');
  runApp(const MaterialApp(home: Scaffold(body: Text('Kiyori 核心调用验证'))));
  WidgetsBinding.instance.addPostFrameCallback((_) async {
    try {
      await RustLib.init();
      final identity = inspectCore(clientProtocolVersion: 1);
      if (identity.product != 'Kiyori' ||
          identity.targetOs != 'windows' ||
          identity.targetArch != 'x86_64') {
        throw StateError('Unexpected Rust target or product identity');
      }
      var rejected = false;
      try {
        inspectCore(clientProtocolVersion: 2);
      } catch (error) {
        if (!error.toString().contains('bridge protocol mismatch')) rethrow;
        rejected = true;
      }
      if (!rejected)
        throw StateError('Mismatched bridge protocol was accepted');
      final fixtureRoot = File(reportPath).parent.parent.parent.path;
      await checkUsageProjection(fixtureRoot);
      final commitFixture = await Directory.systemTemp.createTemp(
        'kiyori-commit-probe-',
      );
      try {
        await checkCommittedResponses(commitFixture);
      } finally {
        await commitFixture.delete(recursive: true);
      }
      final requestFixtures = jsonDecode(
        await File(
          '$fixtureRoot/tools/cross_platform/test/responses_request_parity.json',
        ).readAsString(),
      ) as Map<String, dynamic>;
      var requestCases = 0;
      for (final fixture in requestFixtures['cases'] as List<dynamic>) {
        final row = fixture as Map<String, dynamic>;
        final expectedError = row['error'] as String?;
        String? actual;
        try {
          actual = await compileResponsesRequest(
            clientProtocolVersion: 1,
            chatRequestJson: jsonEncode(row['source']),
            plainReasoningReplay: row['plain'] as bool,
          );
        } catch (error) {
          if (expectedError == null ||
              !error.toString().contains(expectedError))
            rethrow;
        }
        if (expectedError != null) {
          if (actual != null) {
            throw StateError('Invalid request accepted: ${row['name']}');
          }
        } else if (_canonicalJson(jsonDecode(actual!)) !=
            _canonicalJson(row['expected'])) {
          throw StateError('Request wire parity drift: ${row['name']}');
        }
        requestCases++;
      }
      if (requestCases != 31)
        throw StateError('Request fixture coverage drift');
      var requestProtocolRejected = false;
      try {
        await compileResponsesRequest(
          clientProtocolVersion: 2,
          chatRequestJson: '{}',
          plainReasoningReplay: false,
        );
      } catch (error) {
        if (!error.toString().contains('bridge protocol mismatch')) rethrow;
        requestProtocolRejected = true;
      }
      if (!requestProtocolRejected) {
        throw StateError('Request compiler accepted mismatched protocol');
      }
      final toolPort = ToolInvocationPort();
      const toolRequest = ToolInvocationRequest(
        provider: 'openai',
        responseId: 'response-1',
        callId: 'call-1',
        localExecutionId: 'execution-1',
        toolName: 'read_file',
        argumentsJson: '{"path":"README.md"}',
        resourceIdentity: 'workspace',
        generation: 'generation-1',
      );
      final toolReceipt = await toolPort.register(toolRequest);
      if (toolReceipt.status != ToolInvocationStatus.pending ||
          toolReceipt.decision != ToolInvocationDecision.awaitAuthorization ||
          toolReceipt.request.toolName != 'read_file' ||
          toolReceipt.request.localExecutionId != 'execution-1') {
        throw StateError('Rust tool coordination registration drift');
      }
      final approved = await toolPort.approve(toolReceipt);
      if (approved.status != ToolInvocationStatus.approved ||
          approved.decision != ToolInvocationDecision.authorized) {
        throw StateError('Rust tool coordination approval drift');
      }
      final running = await toolPort.claim(approved);
      if (running.status != ToolInvocationStatus.running ||
          running.decision != ToolInvocationDecision.execute ||
          running.attempt != approved.attempt + 1) {
        throw StateError('Rust tool coordination claim drift');
      }
      final completed = await toolPort.complete(running, '{"bytes":42}');
      if (completed.status != ToolInvocationStatus.completed ||
          completed.decision != ToolInvocationDecision.reuse ||
          completed.resultJson != '{"bytes":42}') {
        throw StateError('Rust tool coordination completion drift');
      }
      final reused = await toolPort.claim(completed);
      if (reused.status != ToolInvocationStatus.completed ||
          reused.decision != ToolInvocationDecision.reuse) {
        throw StateError('Rust tool coordination replay drift');
      }
      var toolProtocolRejected = false;
      try {
        await ToolInvocationPort(clientProtocolVersion: 2)
            .register(toolRequest);
      } catch (error) {
        if (!error.toString().contains('bridge protocol mismatch')) rethrow;
        toolProtocolRejected = true;
      }
      if (!toolProtocolRejected) {
        throw StateError('Tool coordination accepted mismatched protocol');
      }
      final memoryPort = MemoryPort();
      final memoryPlan = await memoryPort.planDocument('中文😀');
      if (memoryPlan.spans.length != 1 ||
          memoryPlan.spans.single.start != 0 ||
          memoryPlan.spans.single.end != 4) {
        throw StateError('Rust memory UTF-16 chunk planning drift');
      }
      final largeMemoryId = BigInt.parse('9007199254740993');
      final memoryProjection = await memoryPort.projectGraph(
        MemoryGraphRequest(
          scope: [largeMemoryId, BigInt.from(2)],
          scores: [
            MemoryGraphScore(id: largeMemoryId, score: 1),
            MemoryGraphScore(id: BigInt.from(2), score: 0.5),
          ],
          edges: [
            MemoryGraphEdge(
              source: largeMemoryId,
              target: BigInt.from(2),
              weight: 1,
            ),
            MemoryGraphEdge(
              source: BigInt.from(2),
              target: largeMemoryId,
              weight: 1,
            ),
            MemoryGraphEdge(
              source: largeMemoryId,
              target: BigInt.from(3),
              weight: 1,
            ),
          ],
          edgeWeight: 1,
        ),
      );
      if (memoryProjection.seedIds.length != 2 ||
          memoryProjection.seedIds.first != largeMemoryId ||
          memoryProjection.boosts.length != 2 ||
          memoryProjection.traversed != 2 ||
          (memoryProjection.boosts
                          .firstWhere((boost) => boost.id == largeMemoryId)
                          .score -
                      0.53)
                  .abs() >
              1e-9) {
        throw StateError('Rust memory graph projection drift');
      }
      var memoryProtocolRejected = false;
      try {
        await MemoryPort(clientProtocolVersion: 2).planDocument('中文😀');
      } catch (error) {
        if (!error.toString().contains('bridge protocol mismatch')) rethrow;
        memoryProtocolRejected = true;
      }
      if (!memoryProtocolRejected) {
        throw StateError('Memory port accepted mismatched protocol');
      }
      final compilerFixtures = jsonDecode(
        await File(
          '$fixtureRoot/tools/cross_platform/test/responses_compiler_parity.json',
        ).readAsString(),
      ) as Map<String, dynamic>;
      final requestPort = ResponsesRequestPort();
      for (final fixture
          in compilerFixtures['profile_cases'] as List<dynamic>) {
        final row = fixture as Map<String, dynamic>;
        final result = await requestPort.compile(
          chatRequestJson: '{"messages":[]}',
          intent: ResponsesRequestIntent(
            providerContract: row['generic'] as bool
                ? ResponsesProviderContract.compatible
                : ResponsesProviderContract.openAi,
            deepseekIdentity: row['deepseek'] as bool,
            model: row['model'] as String,
            endpoint: row['endpoint'] as String,
            enableThinking: true,
            thinkingQualityLevel: 3,
            stream: true,
            toolCallEnabled: false,
          ),
        );
        final profile = result.capabilities;
        final actual = {
          'profile_id': profile.profileId,
          'model_family': profile.modelFamily,
          'mapping': profile.qualityMapping,
          'official': profile.officialEndpoint,
          'plain': profile.plainReasoningReplay,
          'disabled': profile.supportsDisabledThinking,
          'summary': profile.autoSummary,
          'replay': profile.encryptedReasoning,
          'background': profile.backgroundSequenceResume,
          'namespace': profile.promptCacheNamespace,
          'strict': profile.strictToolSchemas,
          'search': profile.toolSearch,
        };
        if (_canonicalJson(actual) != _canonicalJson(row['expected'])) {
          throw StateError('Model profile parity drift: ${row['name']}');
        }
      }
      for (final fixture
          in compilerFixtures['pipeline_cases'] as List<dynamic>) {
        final row = fixture as Map<String, dynamic>;
        final expectedError = row['error'] as String?;
        ResponsesRequestPlan? result;
        try {
          result = await requestPort.compile(
            chatRequestJson: jsonEncode(row['source']),
            intent: ResponsesRequestIntent(
              providerContract: row['generic'] as bool
                  ? ResponsesProviderContract.compatible
                  : ResponsesProviderContract.openAi,
              deepseekIdentity: row['deepseek'] as bool,
              model: row['model'] as String,
              endpoint: row['endpoint'] as String,
              enableThinking: row['thinking'] as bool,
              thinkingQualityLevel: row['quality'] as int,
              stream: row['stream'] as bool,
              toolCallEnabled: row['tools_enabled'] as bool,
            ),
          );
        } catch (error) {
          if (expectedError == null ||
              !error.toString().contains(expectedError))
            rethrow;
        }
        if (expectedError != null) {
          if (result != null)
            throw StateError('Invalid model intent accepted: ${row['name']}');
        } else if (_canonicalJson(jsonDecode(result!.requestJson)) !=
            _canonicalJson(row['expected'])) {
          throw StateError('Unified request compilation drift: ${row['name']}');
        }
        if (result != null && row.containsKey('deferred_count')) {
          if (result.deferredFunctionCount != row['deferred_count'] ||
              result.toolSearchAdded != row['search_added']) {
            throw StateError(
              'Tool discovery compilation drift: ${row['name']}',
            );
          }
        }
      }
      var modelProtocolRejected = false;
      try {
        await ResponsesRequestPort(clientProtocolVersion: 2).compile(
          chatRequestJson: '{"messages":[]}',
          intent: const ResponsesRequestIntent(
            providerContract: ResponsesProviderContract.openAi,
            deepseekIdentity: false,
            model: 'gpt-6-astra',
            endpoint: 'https://api.openai.com/v1/responses',
            enableThinking: true,
            thinkingQualityLevel: 3,
            stream: true,
            toolCallEnabled: false,
          ),
        );
      } catch (error) {
        if (!error.toString().contains('bridge protocol mismatch')) rethrow;
        modelProtocolRejected = true;
      }
      if (!modelProtocolRejected) {
        throw StateError('Model request port accepted mismatched protocol');
      }
      final payload = utf8.encode(
        '\uFEFFid: response-1\nevent: delta\ndata: 中😀\n\nretry: 25\n\ndata:\n\n',
      );
      final batches = await decodeModelEventStream(
        Stream.fromIterable(payload.map((byte) => [byte])),
      ).toList();
      final events = batches.expand((batch) => batch.events).toList();
      if (events.length != 2 ||
          events[0].data != '中😀' ||
          events[0].eventType != 'delta' ||
          events[0].lastEventId != 'response-1' ||
          events[1].data != '' ||
          events[1].eventType != 'message' ||
          batches.last.suggestedRetryMillis != BigInt.from(25)) {
        throw StateError('Rust incremental model SSE projection drift');
      }
      final typedStreamPort = ModelEventStreamPort();
      try {
        final typedBatch = await typedStreamPort.feed(
          utf8.encode('id: typed\nevent: delta\ndata: 端口\n\n'),
        );
        if (typedBatch.events.length != 1 ||
            typedBatch.events.single.eventType != 'delta' ||
            typedBatch.events.single.data != '端口' ||
            typedBatch.events.single.lastEventId != 'typed' ||
            typedBatch.suggestedRetryMillis != null ||
            !await typedStreamPort.finish()) {
          throw StateError('Typed model stream port drift');
        }
      } finally {
        typedStreamPort.dispose();
      }
      var truncatedRejected = false;
      try {
        await decodeModelEventStream(
          Stream.value(utf8.encode('data: partial\n')),
        ).drain<void>();
      } on ModelStreamTruncatedException {
        truncatedRejected = true;
      }
      if (!truncatedRejected)
        throw StateError('Incomplete model stream EOF accepted');
      var denseCount = 0;
      await for (final batch in decodeModelEventStream(
        Stream.value(utf8.encode('data\n\n' * 10000)),
      )) {
        denseCount += batch.events.length;
      }
      if (denseCount != 10000)
        throw StateError('Bounded stream batching lost empty data events');
      String toolFrame(Map<String, Object?> value) =>
          'data: ${jsonEncode(value)}\n\n';
      final toolAdded = toolFrame({
        'sequence_number': 2,
        'type': 'response.output_item.added',
        'output_index': 3,
        'item': {
          'type': 'function_call',
          'id': 'item-1',
          'call_id': 'call-1',
          'name': 'echo',
          'arguments': '',
        },
      });
      final toolDelta = toolFrame({
        'sequence_number': 3,
        'type': 'response.function_call_arguments.delta',
        'output_index': 3,
        'item_id': 'item-1',
        'delta': '{"text":"中文"}',
      });
      final toolComplete = toolFrame({
        'sequence_number': 4,
        'type': 'response.completed',
        'response': {
          'id': 'response-1',
          'status': 'completed',
          'output': [
            {
              'type': 'function_call',
              'id': 'item-1',
              'call_id': 'call-1',
              'name': 'echo',
              'arguments': '{ "text": "中文" }',
            },
          ],
        },
      });
      final toolCreated = toolFrame({
        'type': 'response.created',
        'sequence_number': 1,
        'response': {'id': 'response-1'},
      });
      final calls = await decodeResponsesToolGroup(
        decodeModelEventStream(
          Stream.value(
            utf8.encode(
              '$toolCreated$toolAdded$toolDelta${toolComplete}data: [DONE]\n\n',
            ),
          ),
        ),
      );
      if (calls.length != 1 ||
          calls[0].outputIndex != 3 ||
          calls[0].callId != 'call-1' ||
          calls[0].name != 'echo' ||
          calls[0].arguments != '{"text":"中文"}') {
        throw StateError('Responses tool group identity/arguments drift');
      }
      final typedToolPort = ResponsesToolStreamPort();
      List<ResponsesToolCallValue>? typedCalls;
      try {
        await for (final batch in decodeModelEventStream(
          Stream.value(
            utf8.encode(
              '$toolCreated$toolAdded$toolDelta${toolComplete}data: [DONE]\n\n',
            ),
          ),
        )) {
          for (final event in batch.events) {
            final candidate = await typedToolPort.observe(event.data);
            if (candidate != null) typedCalls = candidate;
          }
        }
        await typedToolPort.finish();
      } finally {
        typedToolPort.dispose();
      }
      final toolProjection = typedCalls;
      if (toolProjection == null ||
          toolProjection.length != 1 ||
          toolProjection.single.outputIndex != 3 ||
          toolProjection.single.callId != 'call-1' ||
          toolProjection.single.name != 'echo' ||
          toolProjection.single.arguments != '{"text":"中文"}') {
        throw StateError('Typed Responses tool projection port drift');
      }
      var missingToolTerminalRejected = false;
      try {
        await decodeResponsesToolGroup(
          decodeModelEventStream(
            Stream.value(
              utf8.encode('$toolCreated${toolAdded}data: [DONE]\n\n'),
            ),
          ),
        );
      } catch (error) {
        if (!error.toString().contains('RESPONSES_TOOL_TERMINAL_MISSING'))
          rethrow;
        missingToolTerminalRejected = true;
      }
      if (!missingToolTerminalRejected)
        throw StateError('Missing tool terminal accepted');
      var tailRejected = false;
      try {
        await decodeResponsesToolGroup(
          decodeModelEventStream(
            Stream.value(
              utf8.encode(
                '$toolCreated$toolAdded$toolDelta${toolComplete}data: partial\n',
              ),
            ),
          ),
        );
      } on ModelStreamTruncatedException {
        tailRejected = true;
      }
      if (!tailRejected)
        throw StateError(
          'Tool candidate published despite incomplete stream tail',
        );
      final responseFrames = [
        {
          'type': 'response.created',
          'sequence_number': 1,
          'response': {'id': 'unified-response'},
        },
        {
          'type': 'response.reasoning_summary_text.delta',
          'sequence_number': 2,
          'output_index': 0,
          'summary_index': 0,
          'item_id': 'reasoning-item',
          'delta': '思考',
        },
        {
          'type': 'response.reasoning_summary_text.done',
          'sequence_number': 3,
          'output_index': 0,
          'summary_index': 0,
          'item_id': 'reasoning-item',
          'text': '思考完成',
        },
        {
          'type': 'response.output_text.delta',
          'sequence_number': 4,
          'output_index': 1,
          'content_index': 0,
          'item_id': 'message-item',
          'delta': '中文😀',
        },
        {
          'type': 'response.completed',
          'sequence_number': 5,
          'response': {
            'id': 'unified-response',
            'status': 'completed',
            'output': [
              {
                'type': 'reasoning',
                'id': 'reasoning-item',
                'summary': [
                  {'type': 'summary_text', 'text': '思考完成'},
                ],
                'encrypted_content': 'opaque-replay',
              },
              {
                'type': 'message',
                'id': 'message-item',
                'content': [
                  {'type': 'output_text', 'text': '中文😀！'},
                ],
              },
            ],
            'usage': {
              'input_tokens': 100,
              'output_tokens': 20,
              'input_tokens_details': {
                'cached_tokens': 30,
                'cache_write_tokens': 10,
              },
              'output_tokens_details': {'reasoning_tokens': 12},
            },
          },
        },
      ];
      final unifiedPayload = utf8.encode(
        '${responseFrames.map(toolFrame).join()}data: [DONE]\n\n',
      );
      final updates = await decodeResponsesStream(
        decodeModelEventStream(
          Stream.fromIterable(unifiedPayload.map((byte) => [byte])),
        ),
      ).toList();
      final usage = updates.last.usage;
      if (updates.map((update) => update.textDelta).join() != '中文😀！' ||
          updates.map((update) => update.reasoningDelta).join() != '思考完成' ||
          updates.last.reasoningItemsJson.length != 1 ||
          updates.last.completedTools?.isEmpty != true ||
          usage?.actualInputTokens != 60 ||
          usage?.cachedInputTokens != 30 ||
          usage?.cacheWriteTokens != 10 ||
          usage?.reasoningTokens != 12 ||
          usage?.cacheMetricState != ModelCacheMetricState.reported ||
          updates.any((update) => update.responseId != 'unified-response')) {
        throw StateError('Unified Responses text/reasoning/usage drift');
      }
      final projectionPort = ResponsesStreamPort();
      final typedUpdates = <ResponsesUpdateValue>[];
      try {
        await for (final batch in decodeModelEventStream(
          Stream.fromIterable(unifiedPayload.map((byte) => [byte])),
        )) {
          for (final event in batch.events) {
            final update = await projectionPort.observe(event.data);
            if (update != null) typedUpdates.add(update);
          }
        }
        await projectionPort.finish();
      } finally {
        projectionPort.dispose();
      }
      final typedUsage = typedUpdates.last.usage;
      if (typedUpdates.map((update) => update.textDelta).join() != '中文😀！' ||
          typedUpdates.map((update) => update.reasoningDelta).join() !=
              '思考完成' ||
          typedUpdates.last.reasoningItemsJson.length != 1 ||
          typedUpdates.last.completedTools?.isEmpty != true ||
          typedUsage?.actualInputTokens != 60 ||
          typedUsage?.cachedInputTokens != 30 ||
          typedUsage?.cacheWriteTokens != 10 ||
          typedUsage?.reasoningTokens != 12 ||
          typedUsage?.cacheMetricState != ResponsesCacheMetricValue.reported ||
          typedUpdates.any(
            (update) => update.responseId != 'unified-response',
          )) {
        throw StateError('Typed Responses projection port drift');
      }
      var terminalPublished = false;
      var unifiedTailRejected = false;
      try {
        await for (final update in decodeResponsesStream(
          decodeModelEventStream(
            Stream.value([
              ...unifiedPayload,
              ...utf8.encode('data: partial\n'),
            ]),
          ),
        )) {
          if (update.completedTools != null) terminalPublished = true;
        }
      } on ModelStreamTruncatedException {
        unifiedTailRejected = true;
      }
      if (terminalPublished || !unifiedTailRejected) {
        throw StateError('Unified terminal was published before stream tail');
      }
      // 只搜索本探针创建的夹具，验证桌面真实 FFI 复用已经接管的代码搜索算法。
      final fixture = await Directory.systemTemp.createTemp(
        'kiyori-search-ffi-',
      );
      var searchPassed = false;
      try {
        final sample = File('${fixture.path}/sample.txt');
        await sample.writeAsString('before\nneedle[1]\nneedle1\nend\n');
        final searchPort = const CodeSearchPort();
        final result = await searchPort.search(
          CodeSearchQuery(
            path: sample.path,
            patterns: const ['needle[1]'],
            filePattern: '*',
            caseInsensitive: false,
            literal: true,
            contextLines: 1,
            maxResults: 100,
          ),
        );
        if (result.filesSearched != BigInt.one ||
            result.matches.length != 1 ||
            result.matches.single.firstMatchLine != BigInt.two ||
            result.matches.single.matchCount != BigInt.one ||
            result.matches.single.matchContext !=
                'before\nneedle[1]\nneedle1') {
          throw StateError('Shared code search result drift');
        }
        var missingRejected = false;
        try {
          await searchPort.search(
            CodeSearchQuery(
              path: '${fixture.path}/missing.txt',
              patterns: const ['needle'],
              filePattern: '*',
              caseInsensitive: false,
              literal: false,
              contextLines: 0,
              maxResults: 100,
            ),
          );
        } catch (error) {
          if (!error.toString().contains('missing.txt')) rethrow;
          missingRejected = true;
        }
        if (!missingRejected)
          throw StateError('Missing file search returned success');
        final cancellation = CodeSearchCancellationHandle();
        cancellation.cancel();
        var cancelled = false;
        try {
          await searchPort.searchCancellable(
            CodeSearchQuery(
              path: sample.path,
              patterns: const ['needle'],
              filePattern: '*',
              caseInsensitive: false,
              literal: true,
              contextLines: 0,
              maxResults: 100,
            ),
            cancellation,
          );
        } catch (error) {
          if (!error.toString().contains('code search cancelled')) rethrow;
          cancelled = true;
        }
        if (!cancelled) throw StateError('Cancelled search returned success');
        // 实际在途调用再取消，检查共享读锁下 cancel 不会等待整次搜索结束。
        await sample.writeAsString('needle\n' * 600000);
        final activeCancellation = CodeSearchCancellationHandle();
        final pending = searchPort.searchCancellable(
          CodeSearchQuery(
            path: sample.path,
            patterns: const ['needle'],
            filePattern: '*',
            caseInsensitive: false,
            literal: true,
            contextLines: 0,
            maxResults: 100,
          ),
          activeCancellation,
        );
        activeCancellation.cancel();
        var stopped = false;
        try {
          await pending;
        } catch (error) {
          if (!error.toString().contains('code search cancelled')) rethrow;
          stopped = true;
        }
        if (!stopped) throw StateError('In-flight search was not cancelled');
        searchPassed = true;
      } finally {
        await fixture.delete(recursive: true);
      }
      await File(reportPath).writeAsString(
        jsonEncode({
          'passed': true,
          'firstFrame': true,
          'product': identity.product,
          'targetOs': identity.targetOs,
          'targetArch': identity.targetArch,
          'protocolVersion': identity.protocolVersion,
          'mismatchRejected': rejected,
          'sharedSearchPassed': searchPassed,
          'searchCancellationPassed': true,
          'modelStreamPassed': true,
          'modelStreamPortPassed': true,
          'responsesToolGroupPassed': true,
          'responsesToolProjectionPortPassed': true,
          'responsesProjectionPassed': true,
          'responsesProjectionPortPassed': true,
          'responsesRequestPassed': true,
          'responsesCompilerPassed': true,
          'responsesRequestPortPassed': true,
          'toolCoordinationPassed': true,
          'memoryPassed': true,
          'responsesCommitPassed': true,
        }),
      );
      exit(0);
    } catch (error) {
      await File(
        reportPath,
      ).writeAsString(jsonEncode({'passed': false, 'error': error.toString()}));
      exit(1);
    }
  });
}

String _canonicalJson(Object? value) {
  if (value is Map<String, dynamic>) {
    final keys = value.keys.toList()..sort();
    return '{${keys.map((key) => '${jsonEncode(key)}:${_canonicalJson(value[key])}').join(',')}}';
  }
  if (value is List<dynamic>) {
    return '[${value.map(_canonicalJson).join(',')}]';
  }
  return jsonEncode(value);
}
