import 'package:material_ui/material_ui.dart';
import 'package:kiyori_platform/kiyori_platform.dart';

/// 仅内部混合页的人工消费者；列举/执行需明确点击，未选择会话时不会提交命令。
class FoundationTerminal extends StatefulWidget {
  const FoundationTerminal({super.key});
  @override
  State<FoundationTerminal> createState() => _FoundationTerminalState();
}

class _FoundationTerminalState extends State<FoundationTerminal> {
  final TerminalPort _terminal = TerminalPort();
  final TextEditingController _command = TextEditingController();
  List<TerminalSession> _sessions = const [];
  TerminalSession? _selected;
  TerminalResource? _resource;
  TerminalCommand? _running;
  bool _busy = false;
  String _status = '先在原产品终端打开会话，再点击列举；此页不会创建或切换会话。';

  Future<void> _refresh() async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      final sessions = await _terminal.listSessions();
      if (mounted)
        setState(() {
          _sessions = sessions;
          _selected = null;
          _status = sessions.isEmpty ? '没有现有终端会话，请在原终端中创建。' : '请选择目标会话并输入命令。';
        });
    } catch (error) {
      if (mounted) setState(() => _status = '终端列举失败：${error.runtimeType}');
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _execute() async {
    final selected = _selected;
    if (_busy || selected == null) return;
    setState(() {
      _busy = true;
      _status = '正在检查原工具权限并执行；结果受 30 分钟前台期限约束。';
    });
    try {
      final resource = await _terminal.attach(selected);
      _resource = resource;
      final operation = _terminal.execute(resource, _command.text);
      if (mounted) setState(() => _running = operation);
      final result = await operation.completion;
      if (mounted)
        setState(
          () => _status =
              '退出码 ${result.exitCode}；完成 ${result.completed}；超时 ${result.timedOut}\n'
              '会话健康 ${result.sessionHealthy}；上下文保持 ${result.contextPreserved}\n'
              '收到 ${result.output.length} 个字符；原输出 ${result.originalOutputChars} 个字符；'
              '工具安全截断 ${result.outputTruncated}\n'
              '真实输出与会话继续由原终端显示，本页仅汇报操作事实。',
        );
    } catch (error) {
      if (mounted) setState(() => _status = '终端执行未完成：${error.runtimeType}');
    } finally {
      final resource = _resource;
      _resource = null;
      try {
        if (resource != null) await _terminal.release(resource);
      } catch (error) {
        if (mounted)
          setState(() => _status = '命令结束后清理未确认：${error.runtimeType}');
      }
      if (mounted)
        setState(() {
          _running = null;
          _busy = false;
        });
    }
  }

  Future<void> _cancel() async {
    final running = _running;
    if (running == null) return;
    try {
      await running.cancel();
      if (mounted) setState(() => _status = '该命令取消与收束已确认。');
    } catch (error) {
      if (mounted) setState(() => _status = '取消未确认：${error.runtimeType}');
    }
  }

  @override
  void dispose() {
    _terminal.close().catchError((Object error) {
      debugPrint(
        'Kiyori terminal binding cleanup failed: ${error.runtimeType}',
      );
    });
    _command.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      TextButton(
        onPressed: _busy ? null : _refresh,
        child: const Text('列举现有终端会话'),
      ),
      DropdownButton<TerminalSession>(
        value: _selected,
        isExpanded: true,
        hint: const Text('选择现有会话'),
        items: _sessions
            .map(
              (session) => DropdownMenuItem(
                value: session,
                child: Text('${session.displayName} (${session.kind})'),
              ),
            )
            .toList(),
        onChanged: _busy ? null : (value) => setState(() => _selected = value),
      ),
      TextField(
        controller: _command,
        enabled: !_busy,
        maxLines: 3,
        decoration: const InputDecoration(labelText: '显式终端命令'),
      ),
      Row(
        children: [
          TextButton(
            onPressed: _busy || _selected == null ? null : _execute,
            child: const Text('请求批准并执行'),
          ),
          TextButton(
            onPressed: _running == null ? null : _cancel,
            child: const Text('取消本命令'),
          ),
        ],
      ),
      SelectableText(_status),
    ],
  );
}
