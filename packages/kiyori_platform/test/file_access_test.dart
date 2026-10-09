import 'dart:async';
import 'dart:convert';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:kiyori_platform/kiyori_platform.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel('kiyori/file_access/v1');
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
  late FileAccessPort port;
  late List<MethodCall> calls;

  Map<String, Object?> response(MethodCall call, Map<String, Object?> values) =>
      {
        'protocolVersion': 1,
        'bindingGeneration': 'binding-a',
        'requestId': (call.arguments as Map)['requestId'],
        ...values,
      };

  Future<Object?> handler(MethodCall call) async {
    calls.add(call);
    switch (call.method) {
      case 'openBinding':
        expect(call.arguments, {'protocolVersion': 1});
        return {'protocolVersion': 1, 'bindingGeneration': 'binding-a'};
      case 'selectTextFile':
        expect(
          (call.arguments as Map).keys,
          unorderedEquals([
            'protocolVersion',
            'bindingGeneration',
            'requestId',
          ]),
        );
        return response(call, {
          'cancelled': false,
          'resourceId': 'file-a',
          'displayName': '中文.txt',
        });
      case 'readText':
        const text = '\uFEFF中文😀\r\n';
        return response(call, {
          'resourceId': 'file-a',
          'textBytes': Uint8List.fromList(utf8.encode(text)),
          'byteCount': utf8.encode(text).length,
        });
      case 'release':
        return response(call, {});
      case 'closeBinding':
        return null;
      default:
        throw StateError('Unexpected method ${call.method}');
    }
  }

  setUp(() {
    calls = [];
    port = FileAccessPort();
    messenger.setMockMethodCallHandler(channel, handler);
  });
  tearDown(() async {
    await port.close();
    messenger.setMockMethodCallHandler(channel, null);
  });

  test(
    'selected opaque resource reads complete unicode without receiving a path',
    () async {
      final resource = (await port.selectTextFile())!;
      expect(resource.displayName, '中文.txt');
      final document = await port.readText(resource);
      expect(document.content, '\uFEFF中文😀\r\n');
      expect(document.byteCount, utf8.encode(document.content).length);
      await port.release(resource);
      await port.release(resource);
      expect(calls.where((call) => call.method == 'release').length, 1);
      await expectLater(port.readText(resource), throwsStateError);
    },
  );

  test('selection cancellation creates no resource or read', () async {
    messenger.setMockMethodCallHandler(channel, (call) {
      if (call.method == 'selectTextFile')
        return Future.value(response(call, {'cancelled': true}));
      return handler(call);
    });
    expect(await port.selectTextFile(), isNull);
    expect(calls.where((call) => call.method == 'readText'), isEmpty);
  });

  test(
    'resource cannot cross port ownership even with same native generation',
    () async {
      final resource = (await port.selectTextFile())!;
      final other = FileAccessPort();
      await expectLater(other.readText(resource), throwsStateError);
      await expectLater(other.release(resource), throwsStateError);
      await other.close();
      expect(calls.where((call) => call.method == 'openBinding').length, 1);
    },
  );

  test('stale generation and request identities are rejected', () async {
    for (final key in ['bindingGeneration', 'requestId']) {
      messenger.setMockMethodCallHandler(channel, (call) {
        if (call.method == 'selectTextFile') {
          return Future.value(
            response(call, {
              'cancelled': false,
              'resourceId': 'file-a',
              'displayName': 'a',
              key: 'stale',
            }),
          );
        }
        return handler(call);
      });
      await expectLater(port.selectTextFile(), throwsFormatException);
    }
  });

  test(
    'permission denial is observable and never becomes empty content',
    () async {
      final resource = (await port.selectTextFile())!;
      messenger.setMockMethodCallHandler(channel, (call) {
        if (call.method == 'readText')
          throw PlatformException(code: 'permission_denied');
        return handler(call);
      });
      await expectLater(
        port.readText(resource),
        throwsA(isA<PlatformException>()),
      );
    },
  );

  test(
    'invalid byte count binary and oversized results are rejected',
    () async {
      final resource = (await port.selectTextFile())!;
      for (final values in [
        {'textBytes': Uint8List.fromList(utf8.encode('中')), 'byteCount': 1},
        {
          'textBytes': Uint8List.fromList([65, 0]),
          'byteCount': 2,
        },
        {
          'textBytes': Uint8List.fromList([65]),
          'byteCount': 1048577,
        },
        {
          'resourceId': 'other',
          'textBytes': Uint8List.fromList([65]),
          'byteCount': 1,
        },
        {
          'textBytes': Uint8List.fromList([0xc3, 0x28]),
          'byteCount': 2,
        },
      ]) {
        messenger.setMockMethodCallHandler(channel, (call) {
          if (call.method == 'readText')
            return Future.value(
              response(call, {'resourceId': 'file-a', ...values}),
            );
          return handler(call);
        });
        await expectLater(port.readText(resource), throwsFormatException);
      }
    },
  );

  test('release invalidates a read already in flight', () async {
    final resource = (await port.selectTextFile())!;
    final entered = Completer<void>();
    final reply = Completer<Object?>();
    messenger.setMockMethodCallHandler(channel, (call) {
      if (call.method == 'readText') {
        entered.complete();
        return reply.future;
      }
      return handler(call);
    });
    final read = port.readText(resource);
    final assertion = expectLater(read, throwsStateError);
    await entered.future;
    await port.release(resource);
    reply.complete({
      'protocolVersion': 1,
      'bindingGeneration': 'binding-a',
      'requestId': 'request-2',
      'resourceId': 'file-a',
      'textBytes': Uint8List.fromList([65]),
      'byteCount': 1,
    });
    await assertion;
  });

  test(
    'close invalidates late selection and closes native binding exactly once',
    () async {
      final entered = Completer<void>();
      final reply = Completer<Object?>();
      late MethodCall selection;
      messenger.setMockMethodCallHandler(channel, (call) {
        if (call.method == 'selectTextFile') {
          selection = call;
          entered.complete();
          return reply.future;
        }
        return handler(call);
      });
      final pending = port.selectTextFile();
      final assertion = expectLater(pending, throwsStateError);
      await entered.future;
      await port.close();
      await port.close();
      reply.complete(
        response(selection, {
          'cancelled': false,
          'resourceId': 'old',
          'displayName': 'old',
        }),
      );
      await assertion;
      expect(calls.where((call) => call.method == 'closeBinding').length, 1);
    },
  );

  test('closing before bind completes releases late native binding', () async {
    final entered = Completer<void>();
    final reply = Completer<Object?>();
    messenger.setMockMethodCallHandler(channel, (call) {
      if (call.method == 'openBinding') {
        entered.complete();
        return reply.future;
      }
      return handler(call);
    });
    final pending = port.selectTextFile();
    final assertion = expectLater(pending, throwsStateError);
    await entered.future;
    final close = port.close();
    reply.complete({'protocolVersion': 1, 'bindingGeneration': 'binding-a'});
    await close;
    await assertion;
    expect(calls.where((call) => call.method == 'closeBinding').length, 1);
  });

  test(
    'unsupported native channel reports unavailability without fallback',
    () async {
      messenger.setMockMethodCallHandler(
        channel,
        (_) async => throw MissingPluginException(),
      );
      await expectLater(
        port.selectTextFile(),
        throwsA(isA<MissingPluginException>()),
      );
    },
  );
}
