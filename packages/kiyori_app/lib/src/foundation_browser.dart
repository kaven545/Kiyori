import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:kiyori_platform/kiyori_platform.dart';

/// 人工内部消费者；不自动导航，不显示或存储网页正文/凭据。
class FoundationBrowser extends StatefulWidget {
  const FoundationBrowser({super.key});
  @override
  State<FoundationBrowser> createState() => _FoundationBrowserState();
}

class _FoundationBrowserState extends State<FoundationBrowser> {
  final BrowserPort _browser = BrowserPort();
  final TextEditingController _url = TextEditingController();
  List<BrowserSession> _sessions = const [];
  BrowserSession? _selected;
  BrowserResource? _resource;
  BrowserDocument? _document;
  bool _busy = false;
  String _status = '先在原浏览器打开网页；此页只引用已有会话。';

  Future<void> _run(Future<void> Function() action) async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      await action();
    } catch (error) {
      if (mounted)
        setState(
          () => _status =
              '浏览器操作未完成：${error is PlatformException ? error.code : error.runtimeType}',
        );
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _refresh() => _run(() async {
    final resource = _resource;
    _resource = null;
    _document = null;
    if (resource != null) await _browser.release(resource);
    final sessions = await _browser.listSessions();
    if (mounted)
      setState(() {
        _sessions = sessions;
        _selected = null;
        _status = '已列举 ${sessions.length} 个现有会话，请选择后观察。';
      });
  });

  Future<void> _observe() => _run(() async {
    final selected = _selected;
    if (selected == null) return;
    final previous = _resource;
    _resource = null;
    _document = null;
    if (previous != null) await _browser.release(previous);
    final resource = await _browser.attach(selected);
    _resource = resource;
    final document = await _browser.observe(resource);
    if (mounted)
      setState(() {
        _document = document;
        _status =
            '${document.title}\n${document.url}\n加载中 ${document.loading}；页面完成 ${document.pageLoaded}；SSL 错误 ${document.hasSslError}';
      });
  });

  Future<void> _navigate() => _run(() async {
    final document = _document;
    if (document == null) return;
    // 一次观察只供本次人工操作；失败也必须重新观察，不能自动重试导航副作用。
    setState(() => _document = null);
    await _browser.navigate(document, _url.text);
    if (mounted) setState(() => _status = '导航已受理，可能仍在等待代理或网页加载；请再次观察实际状态。');
  });

  @override
  void dispose() {
    _browser.close().catchError((Object error) {
      debugPrint('Browser binding close failed: ${error.runtimeType}');
    });
    _url.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      const Text('共享浏览器端口（内部）'),
      const SizedBox(height: 8),
      FilledButton(
        onPressed: _busy ? null : _refresh,
        child: const Text('列举现有会话'),
      ),
      DropdownButton<BrowserSession>(
        value: _selected,
        hint: const Text('选择现有网页'),
        items: [
          for (var index = 0; index < _sessions.length; index++)
            DropdownMenuItem(
              value: _sessions[index],
              child: Text('窗口 ${index + 1} · ${_sessions[index].profile}'),
            ),
        ],
        onChanged: _busy
            ? null
            : (session) => setState(() {
                _selected = session;
                _document = null;
              }),
      ),
      OutlinedButton(
        onPressed: _busy || _selected == null ? null : _observe,
        child: const Text('观察当前文档'),
      ),
      TextField(
        controller: _url,
        enabled: !_busy,
        decoration: const InputDecoration(
          labelText: '明确的 HTTP(S) 地址或 about:blank',
        ),
      ),
      FilledButton(
        onPressed: _busy || _document == null ? null : _navigate,
        child: const Text('请求批准并导航'),
      ),
      SelectableText(_status),
    ],
  );
}
