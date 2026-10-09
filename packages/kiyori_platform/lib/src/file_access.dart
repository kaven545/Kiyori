import 'package:flutter/services.dart';

import 'utf8_projection.dart';

/// 资源身份仅在创建它的绑定内有效；URI、绝对路径与持久授权不进入 Dart。
final class SelectedTextResource {
  SelectedTextResource._(this._owner, this._id, this.displayName);
  final FileAccessPort _owner;
  final String _id;
  final String displayName;
  bool _released = false;
}

final class CompleteTextDocument {
  const CompleteTextDocument({required this.content, required this.byteCount});
  final String content;
  final int byteCount;
}

/// 人工选择的只读资源端口。系统选择器决定资源，不能传入路径或伪造授权。
/// close 释放此绑定的临时引用/读取，不撤销其他 owner 的持久权限。
final class FileAccessPort {
  FileAccessPort({MethodChannel? channel})
    : _channel = channel ?? const MethodChannel('kiyori/file_access/v1');

  final MethodChannel _channel;
  Future<String>? _opening;
  String? _generation;
  bool _closed = false;
  int _requestSequence = 0;
  Future<void>? _closing;

  Future<SelectedTextResource?> selectTextFile() async {
    final response = await _invoke('selectTextFile');
    if (_field<bool>(response, 'cancelled')) return null;
    final id = _field<String>(response, 'resourceId');
    if (id.isEmpty) throw const FormatException('Empty file resource identity');
    return SelectedTextResource._(
      this,
      id,
      _field<String>(response, 'displayName'),
    );
  }

  Future<CompleteTextDocument> readText(SelectedTextResource resource) async {
    _requireResource(resource);
    final response = await _invoke('readText', {'resourceId': resource._id});
    _requireResource(resource);
    if (_field<String>(response, 'resourceId') != resource._id) {
      throw const FormatException('File resource identity changed during read');
    }
    final bytes = _field<Uint8List>(response, 'textBytes');
    final count = _field<int>(response, 'byteCount');
    if (count < 0 || count > 1024 * 1024 || bytes.length != count) {
      throw const FormatException('Invalid complete text document');
    }
    // StandardMessageCodec 的字符串 UTF-8 解码会移除开头 BOM；使用 bytes 保留正文身份。
    final content = decodeUtf8PreservingBom(bytes);
    if (content.contains('\u0000'))
      throw const FormatException('Binary text document');
    return CompleteTextDocument(content: content, byteCount: count);
  }

  Future<void> release(SelectedTextResource resource) async {
    if (!identical(resource._owner, this)) {
      throw StateError('Resource belongs to another file access binding');
    }
    if (resource._released) return;
    _requireResource(resource);
    resource._released = true;
    await _invoke('release', {'resourceId': resource._id});
  }

  void _requireResource(SelectedTextResource resource) {
    if (_closed || resource._released || !identical(resource._owner, this)) {
      throw StateError(
        'File resource is released, closed, or belongs to another binding',
      );
    }
  }

  Future<String> _open() async {
    final value = await _channel.invokeMethod<Object?>('openBinding', {
      'protocolVersion': 1,
    });
    final fields = _fields(value);
    if (_field<int>(fields, 'protocolVersion') != 1) {
      throw const FormatException('File access protocol mismatch');
    }
    final generation = _field<String>(fields, 'bindingGeneration');
    if (generation.isEmpty)
      throw const FormatException('Empty file access binding');
    _generation = generation;
    return generation;
  }

  Future<Map<Object?, Object?>> _invoke(
    String method, [
    Map<String, Object?> arguments = const {},
  ]) async {
    if (_closed) throw StateError('File access binding is closed');
    final generation = await (_opening ??= _open());
    if (_closed) throw StateError('File access closed during binding');
    final requestId = 'request-${++_requestSequence}';
    final response = await _channel.invokeMethod<Object?>(method, {
      'protocolVersion': 1,
      'bindingGeneration': generation,
      'requestId': requestId,
      ...arguments,
    });
    if (_closed) throw StateError('File access closed during request');
    final fields = _fields(response);
    if (_field<int>(fields, 'protocolVersion') != 1 ||
        _field<String>(fields, 'bindingGeneration') != generation ||
        _field<String>(fields, 'requestId') != requestId) {
      throw const FormatException('Stale file access response');
    }
    return fields;
  }

  Future<void> close() => _closing ??= _close();

  Future<void> _close() async {
    _closed = true;
    if (_opening == null) return;
    // 打开失败已由原调用报告，没有成功的 native 绑定可释放。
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
  if (value is! Map<Object?, Object?>) {
    throw const FormatException('File access response must be a map');
  }
  return value;
}

T _field<T>(Map<Object?, Object?> fields, String key) {
  final value = fields[key];
  if (value is! T) throw FormatException('Invalid file access field: $key');
  return value;
}
