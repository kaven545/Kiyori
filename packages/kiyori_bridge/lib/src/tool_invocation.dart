import 'dart:convert';

import 'generated/api.dart';

/// Tool invocation status is persisted by the host ledger; this DTO never
/// becomes a second in-memory state owner.
enum ToolInvocationStatus {
  pending('PENDING'),
  approved('APPROVED'),
  running('RUNNING'),
  cancelling('CANCELLING'),
  completed('COMPLETED'),
  failed('FAILED'),
  denied('DENIED'),
  cancelled('CANCELLED'),
  unknown('UNKNOWN');

  const ToolInvocationStatus(this.wire);
  final String wire;

  static ToolInvocationStatus parse(Object? value) => values.firstWhere(
    (candidate) => candidate.wire == value,
    orElse: () => throw FormatException('Invalid tool invocation status'),
  );
}

enum ToolInvocationDecision {
  awaitAuthorization('await_authorization'),
  authorized('authorized'),
  execute('execute'),
  alreadyRunning('already_running'),
  cancelling('cancelling'),
  reuse('reuse'),
  failed('failed'),
  denied('denied'),
  cancelled('cancelled'),
  unknown('unknown');

  const ToolInvocationDecision(this.wire);
  final String wire;

  static ToolInvocationDecision parse(Object? value) => values.firstWhere(
    (candidate) => candidate.wire == value,
    orElse: () => throw FormatException('Invalid tool invocation decision'),
  );
}

/// Commands accepted by the Rust transition rule.
///
/// Keeping the wire spelling here prevents Flutter consumers from inventing
/// ad-hoc action strings. The Rust core remains authoritative and still
/// rejects invalid transitions and stale identities.
enum ToolInvocationAction {
  inspect('inspect'),
  approve('approve'),
  deny('deny'),
  claim('claim'),
  requestCancel('request_cancel'),
  confirmCancelled('confirm_cancelled'),
  complete('complete'),
  fail('fail'),
  markUnknown('unknown'),
  recover('recover'),
  renewAuthorization('renew_authorization');

  const ToolInvocationAction(this.wire);
  final String wire;
}

final class ToolInvocationRequest {
  const ToolInvocationRequest({
    required this.provider,
    required this.responseId,
    required this.callId,
    required this.localExecutionId,
    required this.toolName,
    required this.argumentsJson,
    required this.resourceIdentity,
    required this.generation,
  });

  final String provider;
  final String responseId;
  final String callId;
  final String localExecutionId;
  final String toolName;
  final String argumentsJson;
  final String resourceIdentity;
  final String generation;

  Map<String, Object?> toJson() => {
    'provider': provider,
    'responseId': responseId,
    'callId': callId,
    'localExecutionId': localExecutionId,
    'toolName': toolName,
    'argumentsJson': argumentsJson,
    'resourceIdentity': resourceIdentity,
    'generation': generation,
  };
}

/// A host ledger snapshot returned by the Rust transition rule.
///
/// The receipt is a transport DTO. It is only valid after the host persists
/// the corresponding CAS result, so callers must not execute from a receipt
/// before that transaction completes.
final class ToolInvocationReceipt {
  const ToolInvocationReceipt({
    required this.request,
    required this.argumentsSha256,
    required this.operationId,
    required this.status,
    required this.attempt,
    required this.decision,
    this.resultJson,
    this.error,
  });

  final ToolInvocationRequest request;
  final String argumentsSha256;
  final String operationId;
  final ToolInvocationStatus status;
  final int attempt;
  final ToolInvocationDecision decision;
  final String? resultJson;
  final String? error;

  factory ToolInvocationReceipt.fromJson(String source) {
    final value = jsonDecode(source);
    if (value is! Map<Object?, Object?>) {
      throw const FormatException('Tool invocation receipt must be a map');
    }
    final request = ToolInvocationRequest(
      provider: _text(value, 'provider'),
      responseId: _text(value, 'responseId'),
      callId: _text(value, 'callId'),
      localExecutionId: _text(value, 'localExecutionId'),
      toolName: _text(value, 'toolName'),
      argumentsJson: _text(value, 'argumentsJson'),
      resourceIdentity: _text(value, 'resourceIdentity'),
      generation: _text(value, 'generation'),
    );
    final attempt = value['attempt'];
    if (attempt is! int || attempt < 0) {
      throw const FormatException('Invalid tool invocation attempt');
    }
    return ToolInvocationReceipt(
      request: request,
      argumentsSha256: _text(value, 'argumentsSha256'),
      operationId: _text(value, 'operationId'),
      status: ToolInvocationStatus.parse(value['status']),
      attempt: attempt,
      decision: ToolInvocationDecision.parse(value['decision']),
      resultJson: _optionalText(value, 'resultJson'),
      error: _optionalText(value, 'error'),
    );
  }

  Map<String, Object?> toJson() => {
    ...request.toJson(),
    'argumentsSha256': argumentsSha256,
    'operationId': operationId,
    'status': status.wire,
    'attempt': attempt,
    'resultJson': resultJson,
    'error': error,
    'decision': decision.wire,
  };
}

typedef ToolInvocationCoordinate = Future<String> Function({
  required int clientProtocolVersion,
  required String snapshotJson,
});

/// Typed Flutter adapter for the shared Rust invocation rule.
///
/// The host still owns the durable row, authorization UI and handler. This
/// adapter only sends a candidate snapshot and returns the typed transition.
final class ToolInvocationPort {
  ToolInvocationPort({
    ToolInvocationCoordinate? coordinate,
    int clientProtocolVersion = 1,
  }) : _coordinate = coordinate ?? coordinateToolInvocation,
       _clientProtocolVersion = clientProtocolVersion;

  final ToolInvocationCoordinate _coordinate;
  final int _clientProtocolVersion;

  Future<ToolInvocationReceipt> register(
    ToolInvocationRequest request, {
    ToolInvocationReceipt? snapshot,
  }) => _call({
    'action': 'register',
    'request': request.toJson(),
    'snapshot': snapshot?.toJson(),
  });

  Future<ToolInvocationReceipt> transition({
    required ToolInvocationAction action,
    required ToolInvocationReceipt snapshot,
    String? payload,
  }) => _call({
    'action': action.wire,
    'snapshot': snapshot.toJson(),
    'operationId': snapshot.operationId,
    'resourceIdentity': snapshot.request.resourceIdentity,
    'generation': snapshot.request.generation,
    'attempt': snapshot.attempt,
    'payload': payload,
  });

  Future<ToolInvocationReceipt> inspect(ToolInvocationReceipt snapshot) =>
      transition(action: ToolInvocationAction.inspect, snapshot: snapshot);

  Future<ToolInvocationReceipt> approve(ToolInvocationReceipt snapshot) =>
      transition(action: ToolInvocationAction.approve, snapshot: snapshot);

  Future<ToolInvocationReceipt> deny(ToolInvocationReceipt snapshot) =>
      transition(action: ToolInvocationAction.deny, snapshot: snapshot);

  Future<ToolInvocationReceipt> claim(ToolInvocationReceipt snapshot) =>
      transition(action: ToolInvocationAction.claim, snapshot: snapshot);

  Future<ToolInvocationReceipt> requestCancel(ToolInvocationReceipt snapshot) =>
      transition(
        action: ToolInvocationAction.requestCancel,
        snapshot: snapshot,
      );

  Future<ToolInvocationReceipt> confirmCancelled(
    ToolInvocationReceipt snapshot,
  ) => transition(
    action: ToolInvocationAction.confirmCancelled,
    snapshot: snapshot,
  );

  Future<ToolInvocationReceipt> complete(
    ToolInvocationReceipt snapshot,
    String resultJson,
  ) => transition(
    action: ToolInvocationAction.complete,
    snapshot: snapshot,
    payload: resultJson,
  );

  Future<ToolInvocationReceipt> fail(
    ToolInvocationReceipt snapshot,
    String error,
  ) => transition(
    action: ToolInvocationAction.fail,
    snapshot: snapshot,
    payload: error,
  );

  Future<ToolInvocationReceipt> markUnknown(
    ToolInvocationReceipt snapshot, {
    String? reason,
  }) => transition(
    action: ToolInvocationAction.markUnknown,
    snapshot: snapshot,
    payload: reason,
  );

  Future<ToolInvocationReceipt> recover(ToolInvocationReceipt snapshot) =>
      transition(action: ToolInvocationAction.recover, snapshot: snapshot);

  Future<ToolInvocationReceipt> renewAuthorization(
    ToolInvocationReceipt snapshot,
    String generation,
  ) => transition(
    action: ToolInvocationAction.renewAuthorization,
    snapshot: snapshot,
    payload: generation,
  );

  Future<ToolInvocationReceipt> _call(Map<String, Object?> value) async {
    final source = await _coordinate(
      clientProtocolVersion: _clientProtocolVersion,
      snapshotJson: jsonEncode(value),
    );
    return ToolInvocationReceipt.fromJson(source);
  }
}

String _text(Map<Object?, Object?> value, String key) {
  final result = value[key];
  if (result is! String || result.isEmpty) {
    throw FormatException('Invalid tool invocation field: $key');
  }
  return result;
}

String? _optionalText(Map<Object?, Object?> value, String key) {
  final result = value[key];
  if (result == null) return null;
  if (result is String) return result;
  throw FormatException('Invalid optional tool invocation field: $key');
}
