import 'generated/api.dart';

/// 唯一持久化 writer 的已提交事件。payload 保留提交时的原始字节文本。
final class CommittedProviderEvent {
  const CommittedProviderEvent({
    required this.identity,
    required this.payloadJson,
  });
  final ProviderEventCommitIdentity identity;
  final String payloadJson;
}

final class ProviderEventCommitReceipt {
  const ProviderEventCommitReceipt({
    required this.identity,
    required this.duplicate,
  });
  final ProviderEventCommitIdentity identity;
  final bool duplicate;
}

/// 实现必须原子保存事件、推进游标并更新原消息/审计；返回值取真实事务结果。
/// 不能把 candidate 直接回填，不能以调用完成、网络成功或内存投影冒充事务提交。
abstract interface class ProviderEventCommitPort {
  Stream<CommittedProviderEvent> readCommitted(String localExecutionId);
  Future<ProviderEventCommitReceipt> append({
    required ProviderEventCommitIdentity candidate,
    required String payloadJson,

    /// Rust 生成的待写消息快照；实现须与原始事件、游标一起原子保存。
    required String pendingMessageStateJson,
  });
}

/// 已提交事实重建同一个 Rust 投影，再串行提交与确认新事件。
/// 无账本副本；取消/写入失败/unknown 时 finally 释放候选，恢复读取唯一 writer。
/// complete 仍是工具候选，不是批准；旧已提交 complete 不重复产生可执行组。
Stream<ModelResponseUpdate> decodeCommittedResponsesStream({
  required String localExecutionId,
  required Stream<ModelStreamBatch> input,
  required ProviderEventCommitPort persistence,
}) async* {
  final decoder = CommittedResponsesDecoder(
    clientProtocolVersion: 1,
    localExecutionId: localExecutionId,
  );
  try {
    await for (final event in persistence.readCommitted(localExecutionId)) {
      await decoder.replayCommitted(
        payloadJson: event.payloadJson,
        receipt: event.identity,
      );
    }
    final cursor = await decoder.committedCursor();
    if (cursor != null) {
      if (cursor.eventType == 'response.completed') {
        await decoder.finish();
        return;
      }
      if (const {
        'response.failed',
        'response.error',
        'response.incomplete',
        'response.cancelled',
        'error',
      }.contains(cursor.eventType)) {
        // 终态已在唯一账本中；恢复不订阅传输，也不把失败响应重新 POST。
        throw StateError('RESPONSES_GENERATION_FAILED');
      }
    }
    await for (final batch in input) {
      for (final event in batch.events) {
        if (event.data == '[DONE]') {
          // 没有明确成功终态的 DONE 不能等待中转无限开放，也不能标为成功。
          throw StateError('RESPONSES_TOOL_TERMINAL_MISSING');
        }
        final candidate = await decoder.prepare(payloadJson: event.data);
        final receipt = await persistence.append(
          candidate: candidate,
          payloadJson: event.data,
          pendingMessageStateJson: await decoder.pendingMessageState(),
        );
        final update = await decoder.confirm(
          receipt: receipt.identity,
          duplicate: receipt.duplicate,
        );
        if (update != null) yield update;
        if (candidate.eventType == 'response.completed') {
          // 明确 completed 即收尾；不等待中转 EOF/[DONE]，也不再读下一条事件。
          await decoder.finish();
          return;
        }
      }
    }
    await decoder.finish();
  } finally {
    decoder.dispose();
  }
}
