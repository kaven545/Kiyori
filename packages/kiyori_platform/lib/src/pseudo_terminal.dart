import 'dart:convert';

import 'package:flutter/services.dart';

final class PtySession {
  PtySession._(this._owner, this._id, this.shell);
  final PseudoTerminalPort _owner;
  final String _id;
  final String shell;
  int _sequence = 0;
  bool _closed = false;
  bool _reading = false;
  Future<void>? _closing;
}

final class PtyFrame {
  const PtyFrame(this.bytes, this.eof, this.exitCode);
  final Uint8List bytes;
  final bool eof;
  final int? exitCode;
}

/// 一个输出流使用一个 decoder；严格保留 frame 间的多字节尾部与 VT 控制字节。
final class PtyTextDecoder {
  PtyTextDecoder(void Function(String) onText)
    : _decoder = const Utf8Decoder().startChunkedConversion(
        StringConversionSink.from(_PtyTextSink(onText)),
      );
  final ByteConversionSink _decoder;
  bool _closed = false;
  void add(Uint8List bytes) {
    if (_closed) throw StateError('PTY decoder closed');
    _decoder.add(bytes);
  }

  void close() {
    if (_closed) return;
    _closed = true;
    _decoder.close();
  }
}

final class _PtyTextSink implements Sink<String> {
  _PtyTextSink(this.onText);
  final void Function(String) onText;
  @override
  void add(String data) => onText(data);
  @override
  void close() {}
}

/// 人工可见 PTY 端口，write 仅确认输入字节送达，Ctrl-C 不等于命令取消已收束。
final class PseudoTerminalPort {
  PseudoTerminalPort({MethodChannel? channel})
    : _channel = channel ?? const MethodChannel('kiyori/pty/v1');
  final MethodChannel _channel;
  Future<String>? _opening;
  Future<void>? _closing;
  bool _closed = false;
  int _sequence = 0;

  Future<PtySession> create({int columns = 80, int rows = 24}) async {
    _size(columns, rows);
    final response = await _request('createSession', {
      'columns': columns,
      'rows': rows,
    });
    final shell = _field<String>(response, 'shell');
    if (shell != 'cmd') throw const FormatException('Unknown PTY shell');
    return PtySession._(this, _identity(response, 'resourceId'), shell);
  }

  Future<void> write(PtySession session, String input) async {
    _require(session);
    final bytes = Uint8List.fromList(utf8.encode(input));
    if (bytes.isEmpty || bytes.length > 65536 || bytes.contains(0))
      throw ArgumentError('Invalid PTY input');
    final response = await _request('write', {
      'resourceId': session._id,
      'inputBytes': bytes,
    });
    _require(session);
    _resource(response, session);
    if (_field<int>(response, 'byteCount') != bytes.length)
      throw const FormatException('Incomplete PTY input acknowledgement');
  }

  Future<void> resize(PtySession session, int columns, int rows) async {
    _require(session);
    _size(columns, rows);
    final response = await _request('resize', {
      'resourceId': session._id,
      'columns': columns,
      'rows': rows,
    });
    _require(session);
    _resource(response, session);
  }

  Future<PtyFrame> read(PtySession session) async {
    _require(session);
    if (session._reading) throw StateError('PTY output has one consumer');
    session._reading = true;
    try {
      final response = await _request('read', {'resourceId': session._id});
      _require(session);
      _resource(response, session);
      final sequence = _field<int>(response, 'sequence');
      if (sequence != session._sequence + 1)
        throw const FormatException('PTY output sequence gap or replay');
      final bytes = _field<Uint8List>(response, 'outputBytes');
      final eof = _field<bool>(response, 'eof');
      final exited = _field<bool>(response, 'exited');
      final code = response['exitCode'];
      if (bytes.length > 65536 ||
          (exited && (code is! int || code < 0 || code > 0xffffffff)) ||
          (!exited && code != null)) {
        throw const FormatException('Invalid PTY output facts');
      }
      session._sequence = sequence;
      return PtyFrame(bytes, eof, exited ? code as int : null);
    } finally {
      session._reading = false;
    }
  }

  Future<void> closeSession(PtySession session) {
    if (!identical(session._owner, this))
      throw StateError('PTY belongs to another binding');
    return session._closing ??= _closeSession(session);
  }

  Future<void> _closeSession(PtySession session) async {
    _require(session);
    session._closed = true;
    final response = await _request('closeSession', {
      'resourceId': session._id,
    });
    _resource(response, session);
    if (!_field<bool>(response, 'settled'))
      throw const FormatException('PTY cleanup unconfirmed');
  }

  void _require(PtySession session) {
    if (_closed || session._closed || !identical(session._owner, this))
      throw StateError('PTY closed or belongs to another binding');
  }

  Future<String> _open() async {
    final response = _fields(
      await _channel.invokeMethod<Object?>('openBinding', {
        'protocolVersion': 1,
      }),
    );
    if (_field<int>(response, 'protocolVersion') != 1)
      throw const FormatException('PTY protocol mismatch');
    return _identity(response, 'bindingGeneration');
  }

  Future<Map<Object?, Object?>> _request(
    String method, [
    Map<String, Object?> data = const {},
  ]) async {
    if (_closed) throw StateError('PTY binding closed');
    final generation = await (_opening ??= _open());
    if (_closed) throw StateError('PTY binding closed during operation');
    final request = 'request-${++_sequence}';
    final response = _fields(
      await _channel.invokeMethod<Object?>(method, {
        'protocolVersion': 1,
        'bindingGeneration': generation,
        'requestId': request,
        ...data,
      }),
    );
    if (_closed) throw StateError('PTY binding closed during operation');
    if (_field<int>(response, 'protocolVersion') != 1 ||
        _field<String>(response, 'bindingGeneration') != generation ||
        _field<String>(response, 'requestId') != request)
      throw const FormatException('Stale PTY response');
    return response;
  }

  Future<void> close() => _closing ??= _close();
  Future<void> _close() async {
    _closed = true;
    final opening = _opening;
    if (opening == null) return;
    String generation;
    try {
      generation = await opening;
    } catch (_) {
      return;
    }
    final response = _fields(
      await _channel.invokeMethod<Object?>('closeBinding', {
        'protocolVersion': 1,
        'bindingGeneration': generation,
      }),
    );
    if (_field<int>(response, 'protocolVersion') != 1 ||
        _field<String>(response, 'bindingGeneration') != generation ||
        !_field<bool>(response, 'settled')) {
      throw const FormatException('PTY binding cleanup unconfirmed');
    }
  }
}

void _size(int columns, int rows) {
  if (columns < 2 || columns > 512 || rows < 2 || rows > 256)
    throw ArgumentError('Invalid PTY dimensions');
}

Map<Object?, Object?> _fields(Object? value) {
  if (value is! Map<Object?, Object?>)
    throw const FormatException('PTY response must be a map');
  return value;
}

T _field<T>(Map<Object?, Object?> data, String key) {
  final value = data[key];
  if (value is! T) throw FormatException('Invalid PTY field: $key');
  return value;
}

String _identity(Map<Object?, Object?> data, String key) {
  final value = _field<String>(data, key);
  if (value.isEmpty || value.length > 128)
    throw const FormatException('Invalid PTY identity');
  return value;
}

void _resource(Map<Object?, Object?> data, PtySession session) {
  if (_field<String>(data, 'resourceId') != session._id)
    throw const FormatException('PTY resource identity changed');
}
