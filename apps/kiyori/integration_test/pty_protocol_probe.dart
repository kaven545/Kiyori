import 'dart:convert';
import 'dart:io';

import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:kiyori_platform/kiyori_platform.dart';

/// 真实引擎与 channel 集成；只创建测试 shell，不读写产品数据。
void main() {
  WidgetsFlutterBinding.ensureInitialized();
  const report = String.fromEnvironment('KIYORI_PROBE_REPORT');
  if (report.isEmpty) throw StateError('Explicit report path required');
  runApp(const MaterialApp(home: Scaffold(body: Text('Kiyori PTY 协议验证'))));
  WidgetsBinding.instance.addPostFrameCallback((_) async {
    final port = PseudoTerminalPort();
    final output = StringBuffer();
    final decoder = PtyTextDecoder(output.write);
    var phase = 'firstFrame';
    Future<void> progress(String next) async {
      phase = next;
      await File(report).writeAsString(jsonEncode({'passed': false, 'phase': phase}));
    }
    try {
      await progress('protocol');
      const channel = MethodChannel('kiyori/pty/v1');
      try {
        await channel.invokeMethod<Object?>('openBinding', {
          'protocolVersion': 2,
        });
        throw StateError('Invalid protocol accepted');
      } on PlatformException catch (error) {
        if (error.code != 'protocol_mismatch') rethrow;
      }
      await progress('create');
      final session = await port.create();
      await progress('resize');
      await port.resize(session, 120, 32);
      await port.write(session, 'chcp 65001\r');
      // 直接并发提交，真正验证 native 入队顺序，不由 Dart await 代替原生顺序保证。
      await Future.wait([
        port.write(session, 'set KYR=KI'),
        port.write(session, 'YORI_中文\r'),
        port.write(session, 'echo [%KYR%]\r'),
        port.write(session, 'exit 37\r'),
      ]);
      await progress('read');
      int? exitCode;
      final deadline = DateTime.now().add(const Duration(seconds: 15));
      while (DateTime.now().isBefore(deadline)) {
        final frame = await port.read(session);
        decoder.add(frame.bytes);
        exitCode ??= frame.exitCode;
        if (exitCode == 37 && output.toString().contains('[KIYORI_中文]')) break;
        await Future<void>.delayed(const Duration(milliseconds: 16));
      }
      if (exitCode != 37 || !output.toString().contains('[KIYORI_中文]')) {
        throw StateError('Ordered Unicode output or shell exit absent');
      }
      await progress('closeSession');
      await port.closeSession(session);
      // 关闭仍运行的真实进程树，验证 binding settled 的 OS 收尾回复。
      final running = await port.create();
      await port.write(running, 'ping -t 127.0.0.1\r');
      await progress('closeBinding');
      await port.close();
      await File(report).writeAsString(
        jsonEncode({
          'passed': true,
          'firstFrame': true,
          'ptyProtocolPassed': true,
          'orderedInputPassed': true,
          'unicodePassed': true,
          'naturalExitPassed': true,
          'bindingCleanupSettled': true,
        }),
      );
      exit(0);
    } catch (error) {
      try {
        await port.close();
      } catch (_) {
        /* report preserves failure */
      }
      await File(report).writeAsString(
        jsonEncode({
          'passed': false,
          'failureType': error.runtimeType.toString(),
          'phase': phase,
        }),
      );
      exit(1);
    }
  });
}
