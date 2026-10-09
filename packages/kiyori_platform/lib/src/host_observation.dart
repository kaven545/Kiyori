import 'package:flutter/services.dart';

/// Native owner 的只读投影；未绑定只能表示未知，不能推断真实引擎未初始化。
final class NativeSessionObservation {
  const NativeSessionObservation({
    required this.observed,
    required this.sessionIds,
    required this.activeSessionId,
  });

  final bool observed;
  final List<String> sessionIds;
  final String? activeSessionId;

  factory NativeSessionObservation._decode(Object? value) {
    final fields = _fields(value);
    final observed = _field<bool>(fields, 'observed');
    final rawIds = _field<List<Object?>>(fields, 'sessionIds');
    final ids = rawIds
        .map((value) {
          if (value is! String || value.isEmpty) {
            throw const FormatException('Invalid native session identity');
          }
          return value;
        })
        .toList(growable: false);
    final active = fields['activeSessionId'];
    if (active != null && (active is! String || !ids.contains(active))) {
      throw const FormatException(
        'Active native session is absent from snapshot',
      );
    }
    if (ids.toSet().length != ids.length || (!observed && ids.isNotEmpty)) {
      throw const FormatException('Inconsistent native session observation');
    }
    return NativeSessionObservation(
      observed: observed,
      sessionIds: List.unmodifiable(ids),
      activeSessionId: active as String?,
    );
  }
}

/// 采样序号归观察绑定，不能用于业务写入的 expectedRevision。
final class HostObservation {
  const HostObservation({
    required this.bindingGeneration,
    required this.sampleSequence,
    required this.privateFilesAuthorized,
    required this.externalReadAuthorized,
    required this.persistedReadGrantCount,
    required this.browser,
    required this.terminal,
  });

  final String bindingGeneration;
  final int sampleSequence;
  final bool privateFilesAuthorized;
  final bool externalReadAuthorized;
  final int persistedReadGrantCount;
  final NativeSessionObservation browser;
  final NativeSessionObservation terminal;

  factory HostObservation._decode(Object? value) {
    final fields = _fields(value);
    if (_field<int>(fields, 'protocolVersion') != 1 ||
        _field<String>(fields, 'platform') != 'android') {
      throw const FormatException(
        'Unsupported host observation protocol or platform',
      );
    }
    final generation = _field<String>(fields, 'bindingGeneration');
    final sequence = _field<int>(fields, 'sampleSequence');
    final grants = _field<int>(fields, 'persistedReadGrantCount');
    if (generation.isEmpty || sequence <= 0 || grants < 0) {
      throw const FormatException('Invalid host observation counters');
    }
    return HostObservation(
      bindingGeneration: generation,
      sampleSequence: sequence,
      privateFilesAuthorized: _field<bool>(fields, 'privateFilesAuthorized'),
      externalReadAuthorized: _field<bool>(fields, 'externalReadAuthorized'),
      persistedReadGrantCount: grants,
      browser: NativeSessionObservation._decode(fields['browser']),
      terminal: NativeSessionObservation._decode(fields['terminal']),
    );
  }
}

/// 每次 engine 绑定建立一个观察者；close 只失效本观察者，不释放业务 owner。
final class HostObservationPort {
  HostObservationPort({MethodChannel? channel})
    : _channel = channel ?? const MethodChannel('kiyori/platform_probe/v1');

  final MethodChannel _channel;
  bool _closed = false;
  String? _bindingGeneration;
  int _lastSequence = 0;

  Future<HostObservation> snapshot() async {
    if (_closed) throw StateError('Host observation is closed');
    final response = await _channel.invokeMethod<Object?>('snapshot', {
      'protocolVersion': 1,
    });
    // 页面销毁期间完成的异步调用不能继续发布旧结果。
    if (_closed) throw StateError('Host observation closed during request');
    final observation = HostObservation._decode(response);
    if (_bindingGeneration != null &&
        observation.bindingGeneration != _bindingGeneration) {
      throw StateError('Host observation binding changed; rebind explicitly');
    }
    if (observation.sampleSequence <= _lastSequence) {
      throw StateError('Stale host observation');
    }
    _bindingGeneration = observation.bindingGeneration;
    _lastSequence = observation.sampleSequence;
    return observation;
  }

  void close() => _closed = true;
}

Map<Object?, Object?> _fields(Object? value) {
  if (value is! Map<Object?, Object?>) {
    throw const FormatException('Host observation must be a map');
  }
  return value;
}

T _field<T>(Map<Object?, Object?> fields, String key) {
  final value = fields[key];
  if (value is! T)
    throw FormatException('Invalid host observation field: $key');
  return value;
}
