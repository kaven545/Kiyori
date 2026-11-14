import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:kiyori_platform/kiyori_platform.dart';
import 'package:xterm/xterm.dart';

/// 仅 Windows 内部入口；屏幕 buffer 不持有进程、命令或授权事实。
class FoundationPty extends StatefulWidget {
  const FoundationPty({super.key});
  @override
  State<FoundationPty> createState() => _FoundationPtyState();
}

class _FoundationPtyState extends State<FoundationPty> {
  final PseudoTerminalPort _port = PseudoTerminalPort();
  final Terminal _screen = Terminal(maxLines: 2000);
  PtySession? _session;
  bool _busy = false;
  bool _acceptInput = false;
  int _epoch = 0;
  int _columns = 80;
  int _rows = 24;
  String _status = '点击创建真实 Windows 终端；输入与 Ctrl-C 不代表命令完成。';

  @override
  void initState() {
    super.initState();
    _screen.onOutput = (input) {
      final session = _session;
      if (session != null && _acceptInput) {
        _port.write(session, input).catchError((Object error) {
          if (mounted && identical(_session, session)) {
            setState(() {
              _acceptInput = false;
              _status = '终端输入未确认：${error.runtimeType}，请关闭会话。';
            });
          }
        });
      }
    };
    _screen.onResize = (columns, rows, pixelWidth, pixelHeight) {
      _columns = columns.clamp(2, 512);
      _rows = rows.clamp(2, 256);
      final session = _session;
      if (session != null && _acceptInput) {
        _port.resize(session, _columns, _rows).catchError((Object error) {
          if (mounted && identical(_session, session)) {
            setState(() => _status = '终端尺寸同步失败：${error.runtimeType}');
          }
        });
      }
    };
  }

  Future<void> _create() async {
    if (_busy || _session != null) return;
    setState(() => _busy = true);
    final epoch = ++_epoch;
    try {
      final session = await _port.create(columns: _columns, rows: _rows);
      if (!mounted || epoch != _epoch) return;
      setState(() {
        _session = session;
        _acceptInput = true;
        _status = '真实 cmd 会话已创建。';
      });
      unawaited(_read(session, epoch));
    } catch (error) {
      if (mounted) setState(() => _status = '创建失败：${error.runtimeType}');
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _read(PtySession session, int epoch) async {
    // 单个持续 decoder 保留跨 frame 的 UTF-8 尾字节；逐帧 decode 会损坏多字节字符。
    final decoder = PtyTextDecoder(_screen.write);
    try {
      while (mounted && epoch == _epoch) {
        final frame = await _port.read(session);
        if (!mounted || epoch != _epoch) return;
        decoder.add(frame.bytes);
        if (frame.exitCode != null) {
          setState(() {
            _acceptInput = false;
            _status = 'shell 已退出，退出码 ${frame.exitCode}；关闭会话以释放资源。';
          });
        }
        if (frame.eof) {
          decoder.close();
          setState(() {
            _acceptInput = false;
            _status = frame.exitCode == null
                ? '终端输出已结束，进程退出尚未确认；请关闭会话。'
                : '终端输出结束，退出码 ${frame.exitCode}；请关闭会话。';
          });
          return;
        }
        // 空输出降频，满载仍让出 UI 帧，原生有界队列负责背压。
        await Future<void>.delayed(
          Duration(milliseconds: frame.bytes.isEmpty ? 32 : 8),
        );
      }
    } catch (error) {
      if (mounted && epoch == _epoch) {
        setState(() {
          _acceptInput = false;
          _status = '终端输出未确认：${error.runtimeType}，请关闭会话。';
        });
      }
    }
  }

  Future<void> _close() async {
    final session = _session;
    if (_busy || session == null) return;
    ++_epoch;
    setState(() {
      _busy = true;
      _acceptInput = false;
    });
    try {
      await _port.closeSession(session);
      if (mounted)
        setState(() {
          _session = null;
          _status = '真实进程树和句柄清理已确认。';
        });
    } catch (error) {
      if (mounted) setState(() => _status = '清理未确认：${error.runtimeType}');
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  void dispose() {
    ++_epoch;
    _screen.onOutput = null;
    _screen.onResize = null;
    _port.close().catchError((Object error) {
      debugPrint('Kiyori PTY cleanup unconfirmed: ${error.runtimeType}');
    });
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      Wrap(
        children: [
          TextButton(
            onPressed: _busy || _session != null ? null : _create,
            child: const Text('创建 Windows 终端'),
          ),
          TextButton(
            onPressed: _busy || _session == null ? null : _close,
            child: const Text('关闭会话'),
          ),
        ],
      ),
      Text(_status),
      const SizedBox(height: 8),
      SizedBox(
        height: 360,
        child: TerminalView(_screen, readOnly: !_acceptInput),
      ),
    ],
  );
}
