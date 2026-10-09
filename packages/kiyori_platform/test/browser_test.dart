import 'dart:async';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:kiyori_platform/kiyori_platform.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel('kiyori/browser/v1');
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
  late BrowserPort port;
  late List<MethodCall> calls;
  Map<String, Object?> response(MethodCall call, Map<String, Object?> fields) =>
      {
        'protocolVersion': 1,
        'bindingGeneration': 'binding-a',
        'requestId': (call.arguments as Map)['requestId'],
        ...fields,
      };
  Map<String, Object?> observation(MethodCall call) => response(call, {
    'resourceId': 'resource-a',
    'documentToken': 'document-a',
    'navigationGeneration': 5,
    'url': 'https://example.org/中文',
    'title': '中文标题',
    'loading': true,
    'pageLoaded': false,
    'hasSslError': false,
  });
  Object? handler(MethodCall call) {
    calls.add(call);
    switch (call.method) {
      case 'openBinding':
        return {'protocolVersion': 1, 'bindingGeneration': 'binding-a'};
      case 'listSessions':
        return response(call, {
          'sessions': [
            {'sessionId': 'session-a', 'profile': 'NORMAL'},
          ],
        });
      case 'attachSession':
        return response(call, {
          'resourceId': 'resource-a',
          'sessionId': 'session-a',
          'profile': 'NORMAL',
        });
      case 'observe':
        return observation(call);
      case 'navigate':
        return response(call, {'resourceId': 'resource-a', 'accepted': true});
      case 'release':
        return response(call, {});
      case 'closeBinding':
        return null;
      default:
        throw MissingPluginException();
    }
  }

  Future<BrowserResource> resource() async =>
      port.attach((await port.listSessions()).single);
  setUp(() {
    calls = [];
    port = BrowserPort(channel: channel);
    messenger.setMockMethodCallHandler(channel, (call) async => handler(call));
  });
  tearDown(() async {
    await port.close();
    messenger.setMockMethodCallHandler(channel, null);
  });

  test(
    'navigation submits the observed resource and reports acceptance only',
    () async {
      final selected = await resource();
      final document = await port.observe(selected);
      expect(document.title, '中文标题');
      expect(document.loading, isTrue);
      expect(document.pageLoaded, isFalse);
      await port.navigate(document, 'https://example.net/中文?q=a%20b');
      expect(document.pageLoaded, isFalse);
      final arguments =
          calls.singleWhere((c) => c.method == 'navigate').arguments as Map;
      expect(arguments, {
        'protocolVersion': 1,
        'bindingGeneration': 'binding-a',
        'requestId': 'request-4',
        'resourceId': 'resource-a',
        'documentToken': 'document-a',
        'navigationGeneration': 5,
        'url': 'https://example.net/中文?q=a%20b',
      });
      await port.release(selected);
      await port.release(selected);
      expect(calls.where((c) => c.method == 'release').length, 1);
      await expectLater(
        port.navigate(document, 'about:blank'),
        throwsStateError,
      );
    },
  );

  test('sessions resources and documents cannot cross bindings', () async {
    final session = (await port.listSessions()).single;
    final selected = await port.attach(session);
    final document = await port.observe(selected);
    final other = BrowserPort(channel: channel);
    await expectLater(other.attach(session), throwsStateError);
    await expectLater(other.observe(selected), throwsStateError);
    await expectLater(
      other.navigate(document, 'about:blank'),
      throwsStateError,
    );
    await expectLater(other.release(selected), throwsStateError);
    await other.close();
  });

  test(
    'local schemes credentials malformed URLs never reach navigation',
    () async {
      final document = await port.observe(await resource());
      for (final url in [
        '',
        ' file:///sdcard/a',
        'content://provider/a',
        'javascript:alert(1)',
        'data:text/html,hello',
        'https://user:password@example.org',
        'https://example.org/a b',
        'https://example.org/%zz',
        'https://example.org:0',
        'https://example.org:65536',
        'https://example.org:abc/',
        'https://[invalid]/',
        '//example.org',
        'https://example.org\\a',
        'about:blank#x',
      ]) {
        await expectLater(
          port.navigate(document, url),
          throwsArgumentError,
          reason: url,
        );
      }
      expect(calls.where((c) => c.method == 'navigate'), isEmpty);
      for (final url in [
        'about:blank',
        'https://example.org/中文',
        'HTTP://localhost:8080/',
        'https://[::1]/',
      ]) {
        expect(acceptsBrowserNavigation(url), isTrue, reason: url);
      }
    },
  );

  test(
    'stale response identities and impossible observation are rejected',
    () async {
      final selected = await resource();
      for (final change in [
        {'protocolVersion': 2},
        {'bindingGeneration': 'other'},
        {'requestId': 'other'},
        {'resourceId': 'other'},
        {'documentToken': ''},
        {'navigationGeneration': -1},
        {'url': 'x' * 32769},
        {'loading': 'true'},
      ]) {
        messenger.setMockMethodCallHandler(
          channel,
          (call) async => call.method == 'observe'
              ? {...observation(call), ...change}
              : handler(call),
        );
        await expectLater(port.observe(selected), throwsFormatException);
      }
    },
  );

  test(
    'profile mismatch and duplicate sessions cannot create references',
    () async {
      final session = (await port.listSessions()).single;
      messenger.setMockMethodCallHandler(
        channel,
        (call) async => call.method == 'attachSession'
            ? response(call, {
                'resourceId': 'resource-a',
                'sessionId': 'session-a',
                'profile': 'INCOGNITO',
              })
            : handler(call),
      );
      await expectLater(port.attach(session), throwsFormatException);
      messenger.setMockMethodCallHandler(
        channel,
        (call) async => call.method == 'listSessions'
            ? response(call, {
                'sessions': [
                  {'sessionId': 'same', 'profile': 'NORMAL'},
                  {'sessionId': 'same', 'profile': 'NORMAL'},
                ],
              })
            : handler(call),
      );
      await expectLater(port.listSessions(), throwsFormatException);
    },
  );

  test(
    'permission and stale document errors never retry side effects',
    () async {
      final document = await port.observe(await resource());
      for (final code in [
        'permission_denied',
        'stale_document',
        'navigation_failed',
      ]) {
        var submissions = 0;
        messenger.setMockMethodCallHandler(channel, (call) async {
          if (call.method == 'navigate') {
            submissions++;
            throw PlatformException(code: code);
          }
          return handler(call);
        });
        await expectLater(
          port.navigate(document, 'about:blank'),
          throwsA(isA<PlatformException>().having((e) => e.code, 'code', code)),
        );
        expect(submissions, 1);
      }
    },
  );

  test('release invalidates a late observation before it publishes', () async {
    final selected = await resource();
    final pending = Completer<Object?>();
    MethodCall? observed;
    messenger.setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'observe') {
        observed = call;
        return pending.future;
      }
      return handler(call);
    });
    final operation = port.observe(selected);
    final expectation = expectLater(operation, throwsStateError);
    await Future<void>.delayed(Duration.zero);
    await port.release(selected);
    pending.complete(observation(observed!));
    await expectation;
  });

  test(
    'close during binding open releases that binding without sending operation',
    () async {
      final pending = Completer<Object?>();
      messenger.setMockMethodCallHandler(channel, (call) async {
        if (call.method == 'openBinding') {
          calls.add(call);
          return pending.future;
        }
        return handler(call);
      });
      final operation = port.listSessions();
      final expectation = expectLater(operation, throwsStateError);
      await Future<void>.delayed(Duration.zero);
      final closing = port.close();
      pending.complete({
        'protocolVersion': 1,
        'bindingGeneration': 'binding-a',
      });
      await expectation;
      await closing;
      await port.close();
      expect(calls.where((c) => c.method == 'listSessions'), isEmpty);
      expect(calls.where((c) => c.method == 'closeBinding').length, 1);
    },
  );

  test('concurrent opening assigns identities in actual send order', () async {
    final pending = Completer<Object?>();
    messenger.setMockMethodCallHandler(
      channel,
      (call) async =>
          call.method == 'openBinding' ? pending.future : handler(call),
    );
    final first = port.listSessions();
    final second = port.listSessions();
    pending.complete({'protocolVersion': 1, 'bindingGeneration': 'binding-a'});
    await Future.wait([first, second]);
    expect(calls.map((c) => (c.arguments as Map)['requestId']), [
      'request-1',
      'request-2',
    ]);
  });
}
