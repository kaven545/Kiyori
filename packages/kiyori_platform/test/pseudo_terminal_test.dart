import 'dart:async';
import 'dart:convert';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:kiyori_platform/kiyori_platform.dart';

void main() {
  test(
    'incremental decoder retains split Unicode and VT, rejects incomplete EOF',
    () {
      final output = StringBuffer();
      final decoder = PtyTextDecoder(output.write);
      final bytes = utf8.encode('中😀\u001b[31m');
      for (final byte in bytes) {
        decoder.add(Uint8List.fromList([byte]));
      }
      decoder.close();
      expect(output.toString(), '中😀\u001b[31m');
      final truncated = PtyTextDecoder((_) {});
      truncated.add(Uint8List.fromList([0xe4, 0xb8]));
      expect(truncated.close, throwsFormatException);
      expect(() => decoder.add(Uint8List(0)), throwsStateError);
    },
  );
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel('kiyori/pty/v1');
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
  late PseudoTerminalPort port;
  late List<MethodCall> calls;
  int sequence = 0;
  Map<String, Object?> response(MethodCall call, Map<String, Object?> values) =>
      {
        'protocolVersion': 1,
        'bindingGeneration': 'binding-a',
        'requestId': (call.arguments as Map)['requestId'],
        'resourceId': 'pty-a',
        ...values,
      };
  Future<Object?> handler(MethodCall call) async {
    calls.add(call);
    switch (call.method) {
      case 'openBinding':
        return {'protocolVersion': 1, 'bindingGeneration': 'binding-a'};
      case 'createSession':
        return response(call, {'shell': 'cmd'});
      case 'write':
        return response(call, {
          'byteCount':
              ((call.arguments as Map)['inputBytes'] as Uint8List).length,
        });
      case 'resize':
        return response(call, {});
      case 'read':
        return response(call, {
          'sequence': ++sequence,
          'outputBytes': Uint8List.fromList(utf8.encode('中文\u001b[31m')),
          'eof': false,
          'exited': false,
          'exitCode': null,
        });
      case 'closeSession':
        return response(call, {'settled': true});
      case 'closeBinding':
        return {
          'protocolVersion': 1,
          'bindingGeneration': 'binding-a',
          'settled': true,
        };
      default:
        throw StateError('Unexpected method');
    }
  }

  setUp(() {
    port = PseudoTerminalPort();
    calls = [];
    sequence = 0;
    messenger.setMockMethodCallHandler(channel, handler);
  });
  tearDown(() async {
    // Restore only the close handler after deliberate corrupt-response tests.
    messenger.setMockMethodCallHandler(channel, handler);
    await port.close();
    messenger.setMockMethodCallHandler(channel, null);
  });
  test('Unicode and VT bytes retained; exact close acknowledgement, no implicit command', () async {
    final session = await port.create();
    await port.write(session, '中文\r');
    await port.resize(session, 120, 40);
    expect(utf8.decode((await port.read(session)).bytes), '中文\u001b[31m');
    await port.closeSession(session);
    await port.closeSession(session);
    expect(calls.where((call) => call.method == 'closeSession').length, 1);
    await expectLater(port.read(session), throwsStateError);
  });
  test('foreign resources and malformed input rejected locally', () async {
    final session = await port.create();
    final other = PseudoTerminalPort();
    await expectLater(other.write(session, 'x'), throwsStateError);
    await other.close();
    await expectLater(port.write(session, '\u0000'), throwsArgumentError);
    await expectLater(port.write(session, 'x' * 65537), throwsArgumentError);
    await expectLater(port.resize(session, 1, 24), throwsArgumentError);
    expect(calls.where((call) => call.method == 'write'), isEmpty);
  });
  test('one reader prevents concurrent output theft', () async {
    final session = await port.create();
    final blocked = Completer<Object?>();
    messenger.setMockMethodCallHandler(
      channel,
      (call) => call.method == 'read' ? blocked.future : handler(call),
    );
    final reading = port.read(session);
    await expectLater(port.read(session), throwsStateError);
    await Future<void>.delayed(Duration.zero);
    blocked.complete(response(calls.last, {}));
    await expectLater(reading, throwsFormatException);
  });
  test(
    'sequence replay, stale identity and contradictory exit facts rejected',
    () async {
      final session = await port.create();
      await port.read(session);
      for (final override in <Map<String, Object?>>[
        {'sequence': 1},
        {'resourceId': 'foreign'},
        {'bindingGeneration': 'old'},
        {'exited': false, 'exitCode': 0},
        {'exited': true, 'exitCode': -1},
      ]) {
        messenger.setMockMethodCallHandler(channel, (call) async {
          if (call.method != 'read') return handler(call);
          return response(call, {
            'sequence': 2,
            'outputBytes': Uint8List(0),
            'eof': false,
            'exited': false,
            'exitCode': null,
            ...override,
          });
        });
        await expectLater(port.read(session), throwsFormatException);
      }
    },
  );
  test('close while opening still releases the received binding', () async {
    final blocked = Completer<Object?>();
    messenger.setMockMethodCallHandler(
      channel,
      (call) => call.method == 'openBinding' ? blocked.future : handler(call),
    );
    final creating = port.create();
    final rejected = expectLater(creating, throwsStateError);
    final closing = port.close();
    blocked.complete({'protocolVersion': 1, 'bindingGeneration': 'binding-a'});
    await rejected;
    await closing;
    expect(calls.map((call) => call.method), ['closeBinding']);
  });
  test('unsettled binding close cannot report success', () async {
    await port.create();
    messenger.setMockMethodCallHandler(
      channel,
      (call) async => call.method == 'closeBinding'
          ? {
              'protocolVersion': 1,
              'bindingGeneration': 'binding-a',
              'settled': false,
            }
          : handler(call),
    );
    await expectLater(port.close(), throwsFormatException);
    // close keeps its failed future rather than retrying or pretending cleanup succeeded.
    await expectLater(port.close(), throwsFormatException);
    port = PseudoTerminalPort();
  });
}
