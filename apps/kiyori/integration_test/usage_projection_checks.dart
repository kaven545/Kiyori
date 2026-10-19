import 'dart:convert';
import 'dart:io';

import 'package:kiyori_bridge/kiyori_bridge.dart';

/// 共享期望值经真实 Rust/FRB 与类型化端口投影，不以另一套 Dart 计数算法作参照。
Future<void> checkUsageProjection(String fixtureRoot) async {
  final fixture = jsonDecode(
    await File('$fixtureRoot/tools/cross_platform/test/usage_parity.json')
        .readAsString(),
  ) as Map<String, dynamic>;
  for (final entry in fixture['cases'] as List<dynamic>) {
    final row = entry as Map<String, dynamic>;
    final port = ResponsesStreamPort();
    ResponsesUsageValue? usage;
    try {
      await port.observe(
        '{"type":"response.created","sequence_number":0,"response":{"id":"usage"}}',
      );
      final update = await port.observe(
        jsonEncode({
          'type': 'response.completed',
          'sequence_number': 1,
          'response': {
            'id': 'usage',
            'status': 'completed',
            'output': <dynamic>[],
            'usage': row['usage'],
          },
        }),
      );
      await port.finish();
      usage = update?.usage;
    } finally {
      port.dispose();
    }
    final expected = row['expected'] as Map<String, dynamic>?;
    if (usage == null || expected == null) {
      if (usage != null || expected != null) {
        throw StateError('Usage presence drift: ${row['name']}');
      }
      continue;
    }
    final actual = <String, Object>{
      'totalInputTokens': usage.totalInputTokens,
      'actualInputTokens': usage.actualInputTokens,
      'cachedInputTokens': usage.cachedInputTokens,
      'cacheWriteTokens': usage.cacheWriteTokens,
      'outputTokens': usage.outputTokens,
      'reasoningTokens': usage.reasoningTokens,
      'cacheMetricState': switch (usage.cacheMetricState) {
        ResponsesCacheMetricValue.notReported => 'NOT_REPORTED',
        ResponsesCacheMetricValue.reported => 'REPORTED',
        ResponsesCacheMetricValue.invalid => 'INVALID',
      },
      'outputTokensReported': usage.outputTokensReported,
      'reasoningTokensReported': usage.reasoningTokensReported,
      'cacheWriteTokensReported': usage.cacheWriteTokensReported,
    };
    if (expected.length != actual.length ||
        expected.entries.any((entry) => actual[entry.key] != entry.value)) {
      throw StateError('Usage projection drift: ${row['name']}');
    }
  }
}
