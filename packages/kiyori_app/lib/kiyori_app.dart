import 'package:material_ui/material_ui.dart';
import 'package:kiyori_bridge/kiyori_bridge.dart';
import 'package:kiyori_platform/kiyori_platform.dart';

import 'src/foundation_file_access.dart';
import 'src/foundation_terminal.dart';
import 'src/foundation_browser.dart';
import 'src/foundation_pty.dart';

/// 内部验证入口；平台会话只在用户明确操作后创建或附着。
class KiyoriFoundationApp extends StatelessWidget {
  const KiyoriFoundationApp({super.key});

  Future<CoreBuildIdentity> _inspect() async {
    await RustLib.init();
    return inspectCore(clientProtocolVersion: 1);
  }

  @override
  Widget build(BuildContext context) => MaterialApp(
    title: 'Kiyori',
    theme: ThemeData(colorSchemeSeed: const Color(0xff256db0)),
    home: _FoundationPage(inspect: _inspect),
  );
}

class _FoundationPage extends StatefulWidget {
  const _FoundationPage({required this.inspect});
  final Future<CoreBuildIdentity> Function() inspect;

  @override
  State<_FoundationPage> createState() => _FoundationPageState();
}

class _FoundationPageState extends State<_FoundationPage> {
  late final Future<CoreBuildIdentity> _identity = widget.inspect();
  final HostObservationPort _host = HostObservationPort();
  late final Future<HostObservation>? _hostObservation =
      WidgetsBinding.instance.platformDispatcher.defaultRouteName ==
          '/platform-probe'
      ? _host.snapshot()
      : null;

  @override
  void dispose() {
    _host.close();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    appBar: AppBar(title: const Text('Kiyori 基础接入验证')),
    body: Padding(
      padding: const EdgeInsets.all(24),
      child: FutureBuilder<CoreBuildIdentity>(
        future: _identity,
        builder: (context, snapshot) {
          if (snapshot.hasError) {
            return SelectableText('Rust 桥接失败：${snapshot.error}');
          }
          final identity = snapshot.data;
          if (identity == null) return const CircularProgressIndicator();
          final identityText = SelectableText(
            '${identity.product}\n'
            'Rust target: ${identity.targetOs} / ${identity.targetArch}\n'
            'Bridge protocol: ${identity.protocolVersion}\n\n'
            '基础调用已完成；业务迁移与覆盖升级按专项另行验收。',
            key: const ValueKey('core_identity'),
          );
          if (_hostObservation == null) {
            if (Theme.of(context).platform != TargetPlatform.windows) {
              return identityText;
            }
            return ListView(
              children: [
                identityText,
                const SizedBox(height: 24),
                const FoundationFileAccess(),
                const SizedBox(height: 24),
                const FoundationPty(),
              ],
            );
          }
          return ListView(
            children: [
              identityText,
              const SizedBox(height: 24),
              const FoundationFileAccess(),
              const SizedBox(height: 24),
              const FoundationTerminal(),
              const SizedBox(height: 24),
              const FoundationBrowser(),
              const SizedBox(height: 24),
              FutureBuilder<HostObservation>(
                future: _hostObservation,
                builder: (context, hostSnapshot) {
                  if (hostSnapshot.hasError) {
                    return SelectableText('宿主观察失败：${hostSnapshot.error}');
                  }
                  final host = hostSnapshot.data;
                  if (host == null) return const LinearProgressIndicator();
                  return SelectableText(
                    '原生平台只读观察\n'
                    '私有文件授权：${host.privateFilesAuthorized}\n'
                    '外部读取授权：${host.externalReadAuthorized}\n'
                    '持久读取授权数：${host.persistedReadGrantCount}\n'
                    '共享浏览器观察已绑定：${host.browser.observed}；会话数：${host.browser.sessionIds.length}\n'
                    '原生终端观察已绑定：${host.terminal.observed}；会话数：${host.terminal.sessionIds.length}\n'
                    '采样序号：${host.sampleSequence}\n\n'
                    '观察不创建会话，不执行工具，不授予操作权限。',
                    key: const ValueKey('host_observation'),
                  );
                },
              ),
            ],
          );
        },
      ),
    ),
  );
}
