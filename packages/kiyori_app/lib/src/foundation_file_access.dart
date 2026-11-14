import 'package:material_ui/material_ui.dart';
import 'package:kiyori_platform/kiyori_platform.dart';

/// 仅内部混合页的真实端口消费者；不会改动原产品文件管理器或自动弹出系统选择器。
class FoundationFileAccess extends StatefulWidget {
  const FoundationFileAccess({super.key});

  @override
  State<FoundationFileAccess> createState() => _FoundationFileAccessState();
}

class _FoundationFileAccessState extends State<FoundationFileAccess> {
  final FileAccessPort _files = FileAccessPort();
  bool _busy = false;
  String _status = '请选择 UTF-8 文本文件；完整读取上限为 1 MiB。';

  Future<void> _readSelectedFile() async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      final resource = await _files.selectTextFile();
      if (resource == null) {
        if (mounted) setState(() => _status = '已取消选择。');
        return;
      }
      try {
        final document = await _files.readText(resource);
        if (mounted) {
          setState(
            () => _status =
                '${resource.displayName}\n'
                '已完整读取 ${document.byteCount} 字节 UTF-8 文本。',
          );
        }
      } finally {
        await _files.release(resource);
      }
    } catch (error) {
      if (mounted) setState(() => _status = '文件访问未完成：$error');
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  void dispose() {
    _files.close().catchError((Object error) {
      // 错误代码可诊断；不打印文件名、URI、正文或 provider 返回的私密诊断。
      debugPrint(
        'Kiyori file access binding cleanup failed: ${error.runtimeType}',
      );
    });
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      TextButton.icon(
        onPressed: _busy ? null : _readSelectedFile,
        icon: const Icon(Icons.folder_open),
        label: const Text('选择并读取文本文件'),
      ),
      SelectableText(_status),
    ],
  );
}
