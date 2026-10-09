import 'package:flutter/services.dart';

import 'utf8_projection.dart';

final class TerminalSession {
  TerminalSession._(this._owner, this._id, this.displayName, this.kind);
  final TerminalPort _owner;
  final String _id;
  final String displayName;
  final String kind;
}

final class TerminalResource {
  TerminalResource._(this._owner, this._id, this.session);
  final TerminalPort _owner;
  final String _id;
  final TerminalSession session;
  bool _released = false;
}

final class TerminalCommandResult {
  const TerminalCommandResult({
    required this.output,
    required this.originalOutputChars,
    required this.outputTruncated,
    required this.exitCode,
    required this.completed,
    required this.timedOut,
    required this.sessionHealthy,
    required this.sessionRecovered,
    required this.contextPreserved,
  });
  final String output;
  final int originalOutputChars;
  final bool outputTruncated;
  final int exitCode;
  final bool completed;
  final bool timedOut;
  final bool sessionHealthy;
  final bool sessionRecovered;
  final bool contextPreserved;
}

final class TerminalCommand {
  TerminalCommand._(this._owner, this._id, this.completion);
  final TerminalPort _owner;
  final String _id;
  final Future<TerminalCommandResult> completion;
  Future<void>? _cancelling;
  Future<void> cancel() => _cancelling ??= _owner._cancel(this);
}

/// 现有逻辑终端的实际命令端口。attach 不创建/切换会话，OS/工具批准仍由原 owner 持有。
/// 输出中的 contextPreserved 描述真实 shell；桥绑定代际不能当作 shell generation。
final class TerminalPort {
  TerminalPort({MethodChannel? channel})
    : _channel = channel ?? const MethodChannel('kiyori/terminal/v1');
  final MethodChannel _channel;
  Future<String>? _opening;
  Future<void>? _closing;
  String? _generation;
  bool _closed = false;
  int _sequence = 0;

  Future<List<TerminalSession>> listSessions() async {
    final response = await _request('listSessions');
    final values = _field<List<Object?>>(response, 'sessions');
    final seen = <String>{};
    return List.unmodifiable(
      values.map((value) {
        final fields = _fields(value);
        final id = _field<String>(fields, 'sessionId');
        if (id.isEmpty || !seen.add(id))
          throw const FormatException('Invalid terminal session identity');
        return TerminalSession._(
          this,
          id,
          _field<String>(fields, 'displayName'),
          _field<String>(fields, 'kind'),
        );
      }),
    );
  }

  Future<TerminalResource> attach(TerminalSession session) async {
    if (!identical(session._owner, this))
      throw StateError('Session belongs to another terminal binding');
    final response = await _request('attachSession', {
      'sessionId': session._id,
    });
    if (_field<String>(response, 'sessionId') != session._id) {
      throw const FormatException('Terminal session identity changed');
    }
    final id = _field<String>(response, 'resourceId');
    if (id.isEmpty) throw const FormatException('Empty terminal reference');
    return TerminalResource._(
      this,
      id,
      TerminalSession._(
        this,
        session._id,
        _field<String>(response, 'displayName'),
        _field<String>(response, 'kind'),
      ),
    );
  }

  TerminalCommand execute(
    TerminalResource resource,
    String command, {
    Duration timeout = const Duration(minutes: 30),
  }) {
    _require(resource);
    if (command.trim().isEmpty ||
        command.length > 32768 ||
        command.contains('\u0000') ||
        timeout.inMilliseconds < 1 ||
        timeout.inMilliseconds > 1800000) {
      throw ArgumentError('Invalid command or foreground deadline');
    }
    final request = _nextRequest();
    final completion = _execute(resource, command, timeout, request);
    return TerminalCommand._(this, request, completion);
  }

  Future<TerminalCommandResult> _execute(
    TerminalResource resource,
    String command,
    Duration timeout,
    String request,
  ) async {
    final response = await _request('executeCommand', {
      'resourceId': resource._id,
      'command': command,
      'timeoutMs': timeout.inMilliseconds,
    }, request);
    _require(resource);
    if (_field<String>(response, 'resourceId') != resource._id ||
        _field<String>(response, 'operationId') != request) {
      throw const FormatException('Terminal operation identity changed');
    }
    final bytes = _field<Uint8List>(response, 'outputBytes');
    if (bytes.length > 16 * 1024 * 1024 + 2048)
      throw const FormatException('Terminal output limit exceeded');
    final text = decodeUtf8PreservingBom(bytes);
    final original = _field<int>(response, 'originalOutputChars');
    final truncated = _field<bool>(response, 'outputTruncated');
    final completed = _field<bool>(response, 'completed');
    final timedOut = _field<bool>(response, 'timedOut');
    final healthy = _field<bool>(response, 'sessionHealthy');
    final recovered = _field<bool>(response, 'sessionRecovered');
    final preserved = _field<bool>(response, 'contextPreserved');
    if (original < 0 ||
        text.length > 4 * 1024 * 1024 + 512 ||
        (!truncated && original != text.length) ||
        (truncated && original <= 4 * 1024 * 1024) ||
        (preserved && (!healthy || recovered)) ||
        (recovered && !healthy) ||
        (!completed && !timedOut)) {
      throw const FormatException('Invalid terminal outcome or transcript');
    }
    return TerminalCommandResult(
      output: text,
      originalOutputChars: original,
      outputTruncated: truncated,
      exitCode: _field<int>(response, 'exitCode'),
      completed: completed,
      timedOut: timedOut,
      sessionHealthy: healthy,
      sessionRecovered: recovered,
      contextPreserved: preserved,
    );
  }

  Future<void> _cancel(TerminalCommand operation) async {
    if (!identical(operation._owner, this))
      throw StateError('Command belongs to another binding');
    final response = await _request('cancelCommand', {
      'operationId': operation._id,
    });
    if (_field<String>(response, 'operationId') != operation._id ||
        !_field<bool>(response, 'settled')) {
      throw const FormatException('Terminal cancellation was not confirmed');
    }
  }

  Future<void> release(TerminalResource resource) async {
    if (!identical(resource._owner, this))
      throw StateError('Resource belongs to another terminal binding');
    if (resource._released) return;
    _require(resource);
    resource._released = true;
    await _request('release', {'resourceId': resource._id});
  }

  void _require(TerminalResource resource) {
    if (_closed || resource._released || !identical(resource._owner, this)) {
      throw StateError(
        'Terminal reference is released, closed, or belongs to another binding',
      );
    }
  }

  String _nextRequest() => 'request-${++_sequence}';

  Future<String> _open() async {
    final response = _fields(
      await _channel.invokeMethod<Object?>('openBinding', {
        'protocolVersion': 1,
      }),
    );
    if (_field<int>(response, 'protocolVersion') != 1)
      throw const FormatException('Terminal protocol mismatch');
    final generation = _field<String>(response, 'bindingGeneration');
    if (generation.isEmpty)
      throw const FormatException('Empty terminal binding');
    _generation = generation;
    return generation;
  }

  Future<Map<Object?, Object?>> _request(
    String method, [
    Map<String, Object?> fields = const {},
    String? identity,
  ]) async {
    if (_closed) throw StateError('Terminal binding is closed');
    final request = identity ?? _nextRequest();
    final generation = await (_opening ??= _open());
    if (_closed) throw StateError('Terminal binding closed during request');
    final response = _fields(
      await _channel.invokeMethod<Object?>(method, {
        'protocolVersion': 1,
        'bindingGeneration': generation,
        'requestId': request,
        ...fields,
      }),
    );
    if (_closed) throw StateError('Terminal binding closed during request');
    if (_field<int>(response, 'protocolVersion') != 1 ||
        _field<String>(response, 'bindingGeneration') != generation ||
        _field<String>(response, 'requestId') != request) {
      throw const FormatException('Stale terminal response');
    }
    return response;
  }

  Future<void> close() => _closing ??= _close();
  Future<void> _close() async {
    _closed = true;
    if (_opening == null) return;
    try {
      await _opening;
    } catch (_) {
      return;
    }
    await _channel.invokeMethod<void>('closeBinding', {
      'protocolVersion': 1,
      'bindingGeneration': _generation!,
    });
  }
}

Map<Object?, Object?> _fields(Object? value) {
  if (value is! Map<Object?, Object?>)
    throw const FormatException('Terminal response must be a map');
  return value;
}

T _field<T>(Map<Object?, Object?> fields, String key) {
  final value = fields[key];
  if (value is! T) throw FormatException('Invalid terminal field: $key');
  return value;
}
