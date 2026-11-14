import 'dart:convert';
import 'dart:io';

import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';

/// 真实 Windows channel 合同测试；不打开选择器、不传入或读取任何用户文件。
void main() {
  WidgetsFlutterBinding.ensureInitialized();
  const report = String.fromEnvironment('KIYORI_PROBE_REPORT');
  if (report.isEmpty) throw StateError('Explicit test report path required');
  runApp(const MaterialApp(home: Scaffold(body: Text('Kiyori 文件协议验证'))));
  WidgetsBinding.instance.addPostFrameCallback((_) async {
    const channel = MethodChannel('kiyori/file_access/v1');
    final bindings = <String>[];
    Future<Map<Object?, Object?>> invoke(
      String method,
      Map<String, Object?> fields,
    ) async {
      final value = await channel.invokeMethod<Object?>(method, fields);
      if (value is! Map<Object?, Object?>) throw StateError('Invalid reply');
      return value;
    }

    Future<void> rejected(
      String method,
      Map<String, Object?> fields,
      String code,
    ) async {
      try {
        await channel.invokeMethod<Object?>(method, fields);
      } on PlatformException catch (error) {
        if (error.code == code) return;
        rethrow;
      }
      throw StateError('$method accepted invalid request');
    }

    try {
      await rejected('openBinding', {
        'protocolVersion': 2,
      }, 'protocol_mismatch');
      await rejected('openBinding', {
        'protocolVersion': 1,
        'path': 'unselected.txt',
      }, 'protocol_mismatch');
      for (var i = 0; i < 8; i++) {
        final response = await invoke('openBinding', {'protocolVersion': 1});
        final generation = response['bindingGeneration'];
        if (response['protocolVersion'] != 1 ||
            generation is! String ||
            generation.isEmpty ||
            bindings.contains(generation)) {
          throw StateError('Invalid file binding identity');
        }
        bindings.add(generation);
      }
      await rejected('openBinding', {'protocolVersion': 1}, 'resource_limit');
      await rejected('readText', {
        'protocolVersion': 1,
        'bindingGeneration': bindings.first,
        'requestId': 'read-1',
        'resourceId': 'unselected.txt',
      }, 'stale_resource');
      await rejected('readText', {
        'protocolVersion': 1,
        'bindingGeneration': bindings.first,
        'requestId': 'read-2',
        'resourceId': 'unselected.txt',
        'path': 'unselected.txt',
      }, 'protocol_mismatch');
      final closed = bindings.removeAt(0);
      await channel.invokeMethod<void>('closeBinding', {
        'protocolVersion': 1,
        'bindingGeneration': closed,
      });
      await rejected('closeBinding', {
        'protocolVersion': 1,
        'bindingGeneration': closed,
      }, 'stale_binding');
      await rejected('readText', {
        'protocolVersion': 1,
        'bindingGeneration': closed,
        'requestId': 'read-3',
        'resourceId': 'unselected.txt',
      }, 'stale_binding');
      final replacement = await invoke('openBinding', {'protocolVersion': 1});
      final generation = replacement['bindingGeneration'];
      if (generation is! String || generation == closed) {
        throw StateError('Closed binding identity was reused');
      }
      bindings.add(generation);
      for (final binding in bindings) {
        await channel.invokeMethod<void>('closeBinding', {
          'protocolVersion': 1,
          'bindingGeneration': binding,
        });
      }
      bindings.clear();
      await File(report).writeAsString(
        jsonEncode({
          'passed': true,
          'firstFrame': true,
          'fileAccessProtocolPassed': true,
          'bindingLimit': 8,
          'arbitraryPathsRejected': true,
          'closedBindingsRejected': true,
          'pickerExercised': false,
        }),
      );
      exit(0);
    } catch (error) {
      await File(report).writeAsString(
        jsonEncode({
          'passed': false,
          'failureType': error.runtimeType.toString(),
        }),
      );
      exit(1);
    }
  });
}
