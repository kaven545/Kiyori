import 'dart:async';
import 'dart:convert';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:kiyori_platform/kiyori_platform.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel('kiyori/terminal/v1');
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
  late TerminalPort port;
  late List<MethodCall> calls;
  Map<String, Object?> response(MethodCall call, Map<String, Object?> data) => {
    'protocolVersion': 1,
    'bindingGeneration': 'binding-a',
    'requestId': (call.arguments as Map)['requestId'],
    ...data,
  };
  Map<String, Object?> transcript(
    MethodCall call, {
    String content = '\uFEFF中文\r\n',
  }) => response(call, {
    'resourceId': 'resource-a',
    'operationId': (call.arguments as Map)['requestId'],
    'outputBytes': Uint8List.fromList(utf8.encode(content)),
    'originalOutputChars': content.length,
    'outputTruncated': false,
    'exitCode': 0,
    'completed': true,
    'timedOut': false,
    'sessionHealthy': true,
    'sessionRecovered': false,
    'contextPreserved': true,
  });
  Object? handler(MethodCall call) {
    calls.add(call);
    switch (call.method) {
      case 'openBinding':
        return {'protocolVersion': 1, 'bindingGeneration': 'binding-a'};
      case 'listSessions':
        return response(call, {
          'sessions': [
            {
              'sessionId': 'session-a',
              'displayName': 'Existing terminal',
              'kind': 'LOCAL',
            },
          ],
        });
      case 'attachSession':
        return response(call, {
          'resourceId': 'resource-a',
          'sessionId': 'session-a',
          'displayName': 'Existing terminal',
          'kind': 'LOCAL',
        });
      case 'executeCommand':
        return transcript(call);
      case 'cancelCommand':
        return response(call, {
          'operationId': (call.arguments as Map)['operationId'],
          'settled': true,
        });
      case 'release':
        return response(call, {});
      case 'closeBinding':
        return null;
      default:
        throw MissingPluginException();
    }
  }

  Future<TerminalResource> resource() async =>
      port.attach((await port.listSessions()).single);
  setUp(() {
    calls = [];
    port = TerminalPort(channel: channel);
    messenger.setMockMethodCallHandler(channel, (call) async => handler(call));
  });
  tearDown(() async {
    await port.close();
    messenger.setMockMethodCallHandler(channel, null);
  });

  test(
    'existing resource executes and preserves complete BOM unicode transcript',
    () async {
      final selected = await resource();
      final operation = port.execute(selected, 'printf example');
      final result = await operation.completion;
      expect(result.output, '\uFEFF中文\r\n');
      expect(result.completed, isTrue);
      expect(result.contextPreserved, isTrue);
      final execute = calls.singleWhere(
        (call) => call.method == 'executeCommand',
      );
      expect(
        (execute.arguments as Map).keys,
        unorderedEquals([
          'protocolVersion',
          'bindingGeneration',
          'requestId',
          'resourceId',
          'command',
          'timeoutMs',
        ]),
      );
      final requestIds = calls
          .where((call) => (call.arguments as Map).containsKey('requestId'))
          .map((call) => (call.arguments as Map)['requestId'])
          .toList();
      expect(requestIds, ['request-1', 'request-2', 'request-3']);
      await port.release(selected);
      await port.release(selected);
      expect(calls.where((call) => call.method == 'release').length, 1);
    },
  );

  test('session and resource cannot cross ports', () async {
    final session = (await port.listSessions()).single;
    final selected = await port.attach(session);
    final other = TerminalPort(channel: channel);
    await expectLater(other.attach(session), throwsStateError);
    expect(() => other.execute(selected, 'command'), throwsStateError);
    await expectLater(other.release(selected), throwsStateError);
    await other.close();
  });

  test('invalid command never enters native execution', () async {
    final selected = await resource();
    expect(() => port.execute(selected, ''), throwsArgumentError);
    expect(() => port.execute(selected, 'a\u0000b'), throwsArgumentError);
    expect(
      () => port.execute(selected, 'command', timeout: Duration.zero),
      throwsArgumentError,
    );
    expect(calls.where((call) => call.method == 'executeCommand'), isEmpty);
  });

  test('stale generation and command identity cannot publish output', () async {
    final selected = await resource();
    for (final replacement in [
      {'bindingGeneration': 'other'},
      {'operationId': 'other'},
      {'resourceId': 'other'},
    ]) {
      messenger.setMockMethodCallHandler(
        channel,
        (call) async => call.method == 'executeCommand'
            ? {...transcript(call), ...replacement}
            : handler(call),
      );
      await expectLater(
        port.execute(selected, 'command').completion,
        throwsFormatException,
      );
    }
  });

  test('permission denial stays explicit and is never retried', () async {
    final selected = await resource();
    var executions = 0;
    messenger.setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'executeCommand') {
        executions++;
        throw PlatformException(code: 'permission_denied');
      }
      return handler(call);
    });
    await expectLater(
      port.execute(selected, 'command').completion,
      throwsA(
        isA<PlatformException>().having(
          (error) => error.code,
          'code',
          'permission_denied',
        ),
      ),
    );
    expect(executions, 1);
  });

  test('released resource rejects late command output', () async {
    final selected = await resource();
    final entered = Completer<void>();
    final pending = Completer<Object?>();
    late MethodCall execution;
    messenger.setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'executeCommand') {
        execution = call;
        entered.complete();
        return pending.future;
      }
      return handler(call);
    });
    final operation = port.execute(selected, 'command');
    final assertion = expectLater(operation.completion, throwsStateError);
    await entered.future;
    await port.release(selected);
    pending.complete(transcript(execution));
    await assertion;
  });

  test(
    'cancel waits for native settlement and repeated cancel is idempotent',
    () async {
      final selected = await resource();
      final entered = Completer<void>();
      final pending = Completer<Object?>();
      final cancellation = Completer<Object?>();
      late MethodCall cancel;
      messenger.setMockMethodCallHandler(channel, (call) async {
        if (call.method == 'executeCommand') {
          entered.complete();
          return pending.future;
        }
        if (call.method == 'cancelCommand') {
          cancel = call;
          return cancellation.future;
        }
        return handler(call);
      });
      final operation = port.execute(selected, 'command');
      final failed = expectLater(
        operation.completion,
        throwsA(isA<PlatformException>()),
      );
      await entered.future;
      var settled = false;
      final first = operation.cancel().then((_) => settled = true);
      final second = operation.cancel();
      await Future<void>.delayed(Duration.zero);
      expect(settled, isFalse);
      cancellation.complete(
        response(cancel, {'operationId': 'request-3', 'settled': true}),
      );
      pending.completeError(PlatformException(code: 'operation_cancelled'));
      await first;
      await second;
      await failed;
      expect(settled, isTrue);
    },
  );

  test('malformed transcript or false context facts are rejected', () async {
    final selected = await resource();
    for (final replacement in [
      {
        'outputBytes': Uint8List.fromList([0xc3, 0x28]),
      },
      {'originalOutputChars': -1},
      {'sessionRecovered': true, 'contextPreserved': true},
      {'completed': false, 'timedOut': false},
    ]) {
      messenger.setMockMethodCallHandler(
        channel,
        (call) async => call.method == 'executeCommand'
            ? {...transcript(call), ...replacement}
            : handler(call),
      );
      await expectLater(
        port.execute(selected, 'command').completion,
        throwsFormatException,
      );
    }
  });

  test('missing platform implementation stays unavailable', () async {
    messenger.setMockMethodCallHandler(
      channel,
      (_) async => throw MissingPluginException(),
    );
    await expectLater(
      port.listSessions(),
      throwsA(isA<MissingPluginException>()),
    );
  });

  test(
    'close waits for late binding and invalidates pending response',
    () async {
      final entered = Completer<void>();
      final opening = Completer<Object?>();
      messenger.setMockMethodCallHandler(channel, (call) async {
        if (call.method == 'openBinding') {
          entered.complete();
          return opening.future;
        }
        return handler(call);
      });
      final pending = port.listSessions();
      final assertion = expectLater(pending, throwsStateError);
      await entered.future;
      final closing = port.close();
      opening.complete({
        'protocolVersion': 1,
        'bindingGeneration': 'binding-a',
      });
      await closing;
      await assertion;
      await port.close();
      expect(calls.where((call) => call.method == 'closeBinding').length, 1);
      expect(calls.where((call) => call.method == 'listSessions'), isEmpty);
    },
  );

  test('unconfirmed cancellation never becomes settled success', () async {
    final selected = await resource();
    final operation = port.execute(selected, 'command');
    await operation.completion;
    messenger.setMockMethodCallHandler(
      channel,
      (call) async => call.method == 'cancelCommand'
          ? response(call, {
              'operationId': (call.arguments as Map)['operationId'],
              'settled': false,
            })
          : handler(call),
    );
    await expectLater(operation.cancel(), throwsFormatException);
  });
}
