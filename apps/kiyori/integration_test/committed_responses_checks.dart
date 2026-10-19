import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:kiyori_bridge/kiyori_bridge.dart';

const _created =
    '{"type":"response.created","sequence_number":1,"response":{"id":"r"}}';
const _delta =
    '{"type":"response.output_text.delta","sequence_number":2,"response_id":"r","item_id":"m","output_index":0,"content_index":0,"delta":"中😀"}';
const _complete =
    '{"type":"response.completed","sequence_number":3,"response":{"id":"r","status":"completed","output":[{"type":"message","id":"m","content":[{"type":"output_text","text":"中😀"}]}],"usage":{"input_tokens":5,"output_tokens":2}}}';

/// 仅对测试目录中的真实文件注入事务端口；不实现产品数据库、不触及用户数据。
Future<void> checkCommittedResponses(Directory directory) async {
  final refusalStore = _DiskFixtureWriter(
    File('${directory.path}/refusal.json'),
  );
  final refusalDelta = jsonEncode({
    'type': 'response.refusal.delta',
    'sequence_number': 2,
    'response_id': 'r',
    'item_id': 'm',
    'output_index': 0,
    'content_index': 0,
    'delta': '无法执行',
  });
  final refusalDone = jsonEncode({
    'type': 'response.refusal.done',
    'sequence_number': 3,
    'response_id': 'r',
    'item_id': 'm',
    'output_index': 0,
    'content_index': 0,
    'refusal': '无法执行此请求。',
  });
  final refusalTerminal = jsonEncode({
    'type': 'response.completed',
    'sequence_number': 4,
    'response': {
      'id': 'r',
      'status': 'completed',
      'output': [
        {
          'type': 'message',
          'id': 'm',
          'content': [
            {'type': 'refusal', 'refusal': '无法执行此请求。'},
          ],
        },
      ],
    },
  });
  final refusalUpdates = await decodeCommittedResponsesStream(
    localExecutionId: 'fixture',
    input: _batches([_created, refusalDelta, refusalDone, refusalTerminal]),
    persistence: refusalStore,
  ).toList();
  if (refusalUpdates.map((update) => update.textDelta).join() != '无法执行此请求。' ||
      refusalUpdates.any(
        (update) =>
            update.reasoningObserved || update.reasoningDelta.isNotEmpty,
      ) ||
      refusalUpdates.last.completedTools?.isNotEmpty != false) {
    throw StateError(
      'Refusal was hidden, repeated, or converted to reasoning/tools',
    );
  }
  final store = _DiskFixtureWriter(File('${directory.path}/events.json'));
  final pending = Completer<void>();
  final entered = Completer<void>();
  store.beforeAppend = (identity) async {
    if (identity.sequenceNumber == BigInt.two) {
      entered.complete();
      await pending.future;
    }
  };
  final observed = <ModelResponseUpdate>[];
  final result = decodeCommittedResponsesStream(
    localExecutionId: 'fixture',
    input: _batches([_created, _delta, _complete]),
    persistence: store,
  ).forEach(observed.add);
  await entered.future;
  if (observed.any((update) => update.textDelta.isNotEmpty) ||
      store.events.length != 1) {
    throw StateError('Uncommitted projection escaped writer boundary');
  }
  pending.complete();
  await result;
  if (observed.map((update) => update.textDelta).join() != '中😀' ||
      observed.last.usage?.outputTokens != 2 ||
      observed.last.completedTools == null ||
      store.events.length != 3) {
    throw StateError('Committed projection or terminal usage drift');
  }
  store.beforeAppend = null;
  var inputRead = false;
  Stream<ModelStreamBatch> neverRead() async* {
    inputRead = true;
    throw StateError('Completed durable execution requested transport');
  }

  final replay = await decodeCommittedResponsesStream(
    localExecutionId: 'fixture',
    input: neverRead(),
    persistence: store,
  ).toList();
  if (inputRead || replay.isNotEmpty)
    throw StateError('Recovery replay republished completed response');

  // 提交结果未知：事件实际已写，端口抛错；当前投影不能交付，恢复不能重放旧正文。
  final unknown = _DiskFixtureWriter(File('${directory.path}/unknown.json'));
  unknown.afterAppend = (identity) {
    if (identity.sequenceNumber == BigInt.two)
      throw StateError('FIXTURE_COMMIT_UNKNOWN');
  };
  final saved = <ModelResponseUpdate>[];
  await _expectFailure(
    () => decodeCommittedResponsesStream(
      localExecutionId: 'fixture',
      input: _batches([_created, _delta]),
      persistence: unknown,
    ).forEach(saved.add),
    'FIXTURE_COMMIT_UNKNOWN',
  );
  if (saved.any((update) => update.textDelta.isNotEmpty) ||
      unknown.events.length != 2) {
    throw StateError('Unknown commit emitted text or lost committed evidence');
  }
  unknown.afterAppend = null;
  final resumed = await decodeCommittedResponsesStream(
    localExecutionId: 'fixture',
    input: _batches([_created, _delta, _complete]),
    persistence: unknown,
  ).toList();
  if (resumed.length != 1 ||
      resumed.single.textDelta.isNotEmpty ||
      resumed.single.completedTools == null) {
    throw StateError('Resume or duplicate commit repeated old text');
  }
  final rejected = _DiskFixtureWriter(File('${directory.path}/rejected.json'));
  rejected.beforeAppend = (identity) async {
    if (identity.sequenceNumber == BigInt.two)
      throw StateError('FIXTURE_WRITE_FAILED');
  };
  await _expectFailure(
    () => decodeCommittedResponsesStream(
      localExecutionId: 'fixture',
      input: _batches([_created, _delta]),
      persistence: rejected,
    ).toList(),
    'FIXTURE_WRITE_FAILED',
  );
  if (rejected.events.length != 1)
    throw StateError('Failed write advanced durable cursor');

  final failure = _DiskFixtureWriter(File('${directory.path}/failed.json'));
  final failed = jsonEncode({
    'type': 'response.failed',
    'sequence_number': 2,
    'response_id': 'r',
    'error': {'code': 'fixture'},
  });
  await _expectFailure(
    () => decodeCommittedResponsesStream(
      localExecutionId: 'fixture',
      input: _batches([_created, failed]),
      persistence: failure,
    ).toList(),
    'RESPONSES_GENERATION_FAILED',
  );
  if (failure.events.length != 2)
    throw StateError('Failure terminal was not committed before reporting');
  await _expectFailure(
    () => decodeCommittedResponsesStream(
      localExecutionId: 'fixture',
      input: neverRead(),
      persistence: failure,
    ).toList(),
    'RESPONSES_GENERATION_FAILED',
  );
  if (inputRead) throw StateError('Restored failure reopened transport');
  final storedRows =
      jsonDecode(await store.file.readAsString()) as List<dynamic>;
  final storedRow = storedRows.last as Map<String, dynamic>;
  final storedSnapshot = storedRow['messageState'] as Map<String, dynamic>;
  final storedUsage = storedSnapshot['usage'] as Map<String, dynamic>;
  if (storedSnapshot['status'] != 'COMPLETED' ||
      storedUsage['output_tokens'] != 2) {
    throw StateError('Terminal snapshot did not share event file transaction');
  }
  final missing = _DiskFixtureWriter(File('${directory.path}/missing.json'));
  await _expectFailure(
    () => decodeCommittedResponsesStream(
      localExecutionId: 'fixture',
      input: _batches([_created, '[DONE]']),
      persistence: missing,
    ).toList(),
    'RESPONSES_TOOL_TERMINAL_MISSING',
  );

  // 输入 completed 后保持连接开放；明确终态必须取消订阅而不是等待 EOF。
  final open = StreamController<ModelStreamBatch>();
  final terminalStore = _DiskFixtureWriter(File('${directory.path}/open.json'));
  final terminalResult = decodeCommittedResponsesStream(
    localExecutionId: 'fixture',
    input: open.stream,
    persistence: terminalStore,
  ).toList();
  open.add(_batch([_created, _delta, _complete]));
  await terminalResult.timeout(const Duration(seconds: 5));
  await open.close();

  final conflict = _DiskFixtureWriter(File('${directory.path}/conflict.json'));
  await decodeCommittedResponsesStream(
    localExecutionId: 'fixture',
    input: _batches([_created, _delta, _complete]),
    persistence: conflict,
  ).toList();
  // 已存终态直接返回不读网络；未完状态恢复后错 payload 必须由唯一 writer 拒绝。
  conflict.events = conflict.events.take(2).toList();
  await conflict.file.writeAsString(
    jsonEncode(
      conflict.events
          .map(
            (event) => {
              'identity': _identity(event.identity),
              'payload': event.payloadJson,
            },
          )
          .toList(),
    ),
    flush: true,
  );
  await _expectFailure(
    () => decodeCommittedResponsesStream(
      localExecutionId: 'fixture',
      input: _batches([_delta.replaceFirst('中😀', 'changed')]),
      persistence: conflict,
    ).toList(),
    'FIXTURE_EVENT_CONFLICT',
  );

  final cancellationStore = _DiskFixtureWriter(
    File('${directory.path}/cancel.json'),
  );
  final subscription = StreamIterator(
    decodeCommittedResponsesStream(
      localExecutionId: 'fixture',
      input: _batches([_created, _delta, _complete]),
      persistence: cancellationStore,
    ),
  );
  if (!await subscription.moveNext())
    throw StateError('Missing first committed update');
  await subscription.cancel();
  if (cancellationStore.events.length != 1)
    throw StateError('Cancelled projection kept consuming provider events');

  final wrong = _DiskFixtureWriter(File('${directory.path}/wrong.json'));
  wrong.wrongReceipt = true;
  await _expectFailure(
    () => decodeCommittedResponsesStream(
      localExecutionId: 'fixture',
      input: _batches([_created]),
      persistence: wrong,
    ).toList(),
    'RESPONSES_COMMIT_IDENTITY_CONFLICT',
  );
}

Future<void> _expectFailure(
  Future<Object?> Function() action,
  String code,
) async {
  try {
    await action();
  } catch (error) {
    if (!error.toString().contains(code)) rethrow;
    return;
  }
  throw StateError('Expected failure not observed: $code');
}

Stream<ModelStreamBatch> _batches(List<String> events) =>
    Stream.value(_batch(events));
ModelStreamBatch _batch(List<String> events) => ModelStreamBatch(
  events: events
      .map(
        (payload) => ModelStreamEvent(
          eventType: 'message',
          data: payload,
          lastEventId: '',
        ),
      )
      .toList(),
);

final class _DiskFixtureWriter implements ProviderEventCommitPort {
  _DiskFixtureWriter(this.file);
  final File file;
  List<CommittedProviderEvent> events = [];
  Future<void> Function(ProviderEventCommitIdentity)? beforeAppend;
  void Function(ProviderEventCommitIdentity)? afterAppend;
  bool wrongReceipt = false;

  @override
  Stream<CommittedProviderEvent> readCommitted(String localExecutionId) async* {
    events = await _read();
    for (final event in events) {
      if (event.identity.localExecutionId != localExecutionId)
        throw StateError('FIXTURE_EXECUTION_CONFLICT');
      yield event;
    }
  }

  @override
  Future<ProviderEventCommitReceipt> append({
    required ProviderEventCommitIdentity candidate,
    required String payloadJson,
    required String pendingMessageStateJson,
  }) async {
    await beforeAppend?.call(candidate);
    events = await _read();
    final existing = events
        .where(
          (event) => event.identity.sequenceNumber == candidate.sequenceNumber,
        )
        .firstOrNull;
    if (existing != null) {
      if (jsonEncode(_identity(existing.identity)) !=
              jsonEncode(_identity(candidate)) ||
          existing.payloadJson != payloadJson) {
        throw StateError('FIXTURE_EVENT_CONFLICT');
      }
      return ProviderEventCommitReceipt(
        identity: existing.identity,
        duplicate: true,
      );
    }
    final projected =
        jsonDecode(pendingMessageStateJson) as Map<String, dynamic>;
    if (projected['remoteResponseId'] != candidate.responseId ||
        projected['lastAppliedSequence'] != candidate.sequenceNumber.toInt()) {
      throw StateError(
        'Pending message snapshot disagrees with writer identity',
      );
    }
    if (candidate.sequenceNumber == BigInt.two &&
        candidate.eventType == 'response.output_text.delta') {
      final item =
          (projected['outputItems'] as List<dynamic>).single
              as Map<String, dynamic>;
      final part =
          (item['content'] as List<dynamic>).single as Map<String, dynamic>;
      if (part['text'] != '中😀') {
        throw StateError('Middle text delta missing from durable candidate');
      }
    }
    final next = events.isEmpty
        ? BigInt.one
        : events.last.identity.sequenceNumber + BigInt.one;
    if (candidate.sequenceNumber != next)
      throw StateError('FIXTURE_SEQUENCE_GAP');
    final content = [
      ...events,
      CommittedProviderEvent(identity: candidate, payloadJson: payloadJson),
    ];
    final staged = File('${file.path}.pending');
    await staged.writeAsString(
      jsonEncode(
        content
            .map(
              (event) => {
                'identity': _identity(event.identity),
                'payload': event.payloadJson,
                if (event.identity.sequenceNumber == candidate.sequenceNumber)
                  'messageState': projected,
              },
            )
            .toList(),
      ),
      flush: true,
    );
    await staged.rename(file.path);
    events = await _read();
    afterAppend?.call(events.last.identity);
    if (wrongReceipt) {
      final original = events.last.identity;
      return ProviderEventCommitReceipt(
        identity: ProviderEventCommitIdentity(
          localExecutionId: 'other',
          responseId: original.responseId,
          sequenceNumber: original.sequenceNumber,
          eventType: original.eventType,
          payloadSha256: original.payloadSha256,
        ),
        duplicate: false,
      );
    }
    return ProviderEventCommitReceipt(
      identity: events.last.identity,
      duplicate: false,
    );
  }

  Future<List<CommittedProviderEvent>> _read() async {
    if (!await file.exists()) return [];
    return (jsonDecode(await file.readAsString()) as List<dynamic>).map((row) {
      final value = row as Map<String, dynamic>;
      final identity = value['identity'] as Map<String, dynamic>;
      return CommittedProviderEvent(
        payloadJson: value['payload'] as String,
        identity: ProviderEventCommitIdentity(
          localExecutionId: identity['execution'] as String,
          responseId: identity['response'] as String,
          sequenceNumber: BigInt.parse(identity['sequence'] as String),
          eventType: identity['type'] as String,
          payloadSha256: identity['sha256'] as String,
        ),
      );
    }).toList();
  }
}

Map<String, Object> _identity(ProviderEventCommitIdentity value) => {
  'execution': value.localExecutionId,
  'response': value.responseId,
  'sequence': value.sequenceNumber.toString(),
  'type': value.eventType,
  'sha256': value.payloadSha256,
};
