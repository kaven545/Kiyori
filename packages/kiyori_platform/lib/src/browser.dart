import 'package:flutter/services.dart';

final class BrowserSession {
  BrowserSession._(this._owner, this._id, this.profile);
  final BrowserPort _owner;
  final String _id;
  final String profile;
}

final class BrowserResource {
  BrowserResource._(this._owner, this._id, this.session);
  final BrowserPort _owner;
  final String _id;
  final BrowserSession session;
  bool _released = false;
}

/// 文档身份只用于当前资源的条件操作，不是持久网页记录或权限。
final class BrowserDocument {
  BrowserDocument._(
    this._resource,
    this._token,
    this._navigation,
    this.url,
    this.title,
    this.loading,
    this.pageLoaded,
    this.hasSslError,
  );
  final BrowserResource _resource;
  final String _token;
  final int _navigation;
  final String url;
  final String title;
  final bool loading;
  final bool pageLoaded;
  final bool hasSslError;
}

/// 引用同一原生 WebSession；导航返回受理事实，页面就绪须再次 observe。
final class BrowserPort {
  BrowserPort({MethodChannel? channel})
    : _channel = channel ?? const MethodChannel('kiyori/browser/v1');
  final MethodChannel _channel;
  Future<String>? _opening;
  Future<void>? _closing;
  bool _closed = false;
  int _sequence = 0;

  Future<List<BrowserSession>> listSessions() async {
    final fields = await _request('listSessions');
    final values = _field<List<Object?>>(fields, 'sessions');
    if (values.length > 256)
      throw const FormatException('Browser session limit exceeded');
    final seen = <String>{};
    return List.unmodifiable(
      values.map((value) {
        final session = _fields(value);
        final id = _identity(session, 'sessionId');
        if (!seen.add(id))
          throw const FormatException('Duplicate browser session');
        return BrowserSession._(this, id, _profile(session));
      }),
    );
  }

  Future<BrowserResource> attach(BrowserSession session) async {
    if (!identical(session._owner, this))
      throw StateError('Browser session belongs to another binding');
    final fields = await _request('attachSession', {'sessionId': session._id});
    if (_field<String>(fields, 'sessionId') != session._id ||
        _profile(fields) != session.profile) {
      throw const FormatException('Browser session identity changed');
    }
    return BrowserResource._(this, _identity(fields, 'resourceId'), session);
  }

  Future<BrowserDocument> observe(BrowserResource resource) async {
    _require(resource);
    final fields = await _request('observe', {'resourceId': resource._id});
    _require(resource);
    _resourceResponse(fields, resource);
    final token = _identity(fields, 'documentToken');
    final navigation = _field<int>(fields, 'navigationGeneration');
    final url = _field<String>(fields, 'url');
    final title = _field<String>(fields, 'title');
    if (navigation < 0 ||
        navigation > 0x7fffffffffffffff ||
        url.length > 32768 ||
        title.length > 8192) {
      throw const FormatException(
        'Browser observation exceeds protocol limits',
      );
    }
    return BrowserDocument._(
      resource,
      token,
      navigation,
      url,
      title,
      _field<bool>(fields, 'loading'),
      _field<bool>(fields, 'pageLoaded'),
      _field<bool>(fields, 'hasSslError'),
    );
  }

  Future<void> navigate(BrowserDocument document, String url) async {
    final resource = document._resource;
    _require(resource);
    if (!acceptsBrowserNavigation(url))
      throw ArgumentError('Expected an explicit HTTP(S) or blank URL');
    final fields = await _request('navigate', {
      'resourceId': resource._id,
      'documentToken': document._token,
      'navigationGeneration': document._navigation,
      'url': url,
    });
    _require(resource);
    _resourceResponse(fields, resource);
    if (!_field<bool>(fields, 'accepted'))
      throw const FormatException('Browser navigation was not accepted');
  }

  Future<void> release(BrowserResource resource) async {
    if (!identical(resource._owner, this))
      throw StateError('Browser reference belongs to another binding');
    if (resource._released) return;
    _require(resource);
    resource._released = true;
    await _request('release', {'resourceId': resource._id});
  }

  void _require(BrowserResource resource) {
    if (_closed || resource._released || !identical(resource._owner, this)) {
      throw StateError(
        'Browser reference is released, closed, or belongs to another binding',
      );
    }
  }

  Future<String> _open() async {
    final fields = _fields(
      await _channel.invokeMethod<Object?>('openBinding', {
        'protocolVersion': 1,
      }),
    );
    if (_field<int>(fields, 'protocolVersion') != 1)
      throw const FormatException('Browser protocol mismatch');
    return _identity(fields, 'bindingGeneration');
  }

  Future<Map<Object?, Object?>> _request(
    String method, [
    Map<String, Object?> fields = const {},
  ]) async {
    if (_closed) throw StateError('Browser binding is closed');
    final generation = await (_opening ??= _open());
    if (_closed) throw StateError('Browser binding closed during request');
    // 身份在实际发送时取得，异步 open 不能颠倒提交顺序。
    final request = 'request-${++_sequence}';
    final response = _fields(
      await _channel.invokeMethod<Object?>(method, {
        'protocolVersion': 1,
        'bindingGeneration': generation,
        'requestId': request,
        ...fields,
      }),
    );
    if (_closed) throw StateError('Browser binding closed during request');
    if (_field<int>(response, 'protocolVersion') != 1 ||
        _field<String>(response, 'bindingGeneration') != generation ||
        _field<String>(response, 'requestId') != request) {
      throw const FormatException('Stale browser response');
    }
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
    await _channel.invokeMethod<void>('closeBinding', {
      'protocolVersion': 1,
      'bindingGeneration': generation,
    });
  }
}

bool acceptsBrowserNavigation(String url) {
  if (url.isEmpty ||
      url.length > 8192 ||
      url.codeUnits.any((unit) => unit <= 32 || unit == 127) ||
      url.contains('\\'))
    return false;
  if (url == 'about:blank') return true;
  // Uri.parse 会修补非法 percent 转义，须在解析前拒绝这些输入。
  if (RegExp(r'%(?![0-9a-fA-F]{2})').hasMatch(url)) return false;
  try {
    final uri = Uri.tryParse(url);
    return uri != null &&
        (uri.scheme == 'http' || uri.scheme == 'https') &&
        uri.hasAuthority &&
        uri.host.isNotEmpty &&
        uri.userInfo.isEmpty &&
        (!uri.hasPort || (uri.port >= 1 && uri.port <= 65535));
  } on FormatException {
    // host/port 的检查也可能在 getter 中解析；无效输入统一拒绝而非漏出解析异常。
    return false;
  }
}

Map<Object?, Object?> _fields(Object? value) {
  if (value is! Map<Object?, Object?>)
    throw const FormatException('Browser response must be a map');
  return value;
}

T _field<T>(Map<Object?, Object?> fields, String key) {
  final value = fields[key];
  if (value is! T) throw FormatException('Invalid browser field: $key');
  return value;
}

String _identity(Map<Object?, Object?> fields, String key) {
  final value = _field<String>(fields, key);
  if (value.isEmpty || value.length > 128)
    throw FormatException('Invalid browser identity: $key');
  return value;
}

String _profile(Map<Object?, Object?> fields) {
  final value = _field<String>(fields, 'profile');
  if (value != 'NORMAL' && value != 'INCOGNITO')
    throw const FormatException('Unknown browser profile');
  return value;
}

void _resourceResponse(Map<Object?, Object?> fields, BrowserResource resource) {
  if (_field<String>(fields, 'resourceId') != resource._id)
    throw const FormatException('Browser resource identity changed');
}
