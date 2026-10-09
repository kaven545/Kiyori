import 'dart:async';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:kiyori_platform/kiyori_platform.dart';

Map<String, Object?> snapshot({
  int sequence = 1,
  String generation = 'binding-a',
}) => {
  'protocolVersion': 1,
  'platform': 'android',
  'bindingGeneration': generation,
  'sampleSequence': sequence,
  'privateFilesAuthorized': true,
  'externalReadAuthorized': false,
  'persistedReadGrantCount': 0,
  'browser': {
    'observed': true,
    'sessionIds': ['manual-tab'],
    'activeSessionId': 'manual-tab',
  },
  'terminal': {
    'observed': false,
    'sessionIds': <String>[],
    'activeSessionId': null,
  },
};

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel('kiyori/platform_probe/v1');
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
  late HostObservationPort port;

  setUp(() => port = HostObservationPort());
  tearDown(() {
    port.close();
    messenger.setMockMethodCallHandler(channel, null);
  });

  test(
    'projects existing manual session and real denied external access',
    () async {
      messenger.setMockMethodCallHandler(channel, (call) async {
        expect(call.method, 'snapshot');
        expect(call.arguments, {'protocolVersion': 1});
        return snapshot();
      });
      final observed = await port.snapshot();
      expect(observed.browser.activeSessionId, 'manual-tab');
      expect(observed.externalReadAuthorized, isFalse);
      expect(observed.terminal.observed, isFalse);
      expect(
        () => observed.browser.sessionIds.add('duplicate'),
        throwsUnsupportedError,
      );
    },
  );

  test('close invalidates in-flight callback', () async {
    final response = Completer<Object?>();
    final entered = Completer<void>();
    messenger.setMockMethodCallHandler(channel, (_) {
      entered.complete();
      return response.future;
    });
    final request = port.snapshot();
    final assertion = expectLater(request, throwsStateError);
    await entered.future;
    port.close();
    response.complete(snapshot());
    await assertion;
    await expectLater(port.snapshot(), throwsStateError);
  });

  test('new binding cannot silently reuse former generation', () async {
    var generation = 'binding-a';
    messenger.setMockMethodCallHandler(
      channel,
      (_) async => snapshot(generation: generation),
    );
    await port.snapshot();
    generation = 'binding-b';
    await expectLater(port.snapshot(), throwsStateError);
  });

  test('out-of-order sample cannot overwrite newer observation', () async {
    var sequence = 3;
    messenger.setMockMethodCallHandler(
      channel,
      (_) async => snapshot(sequence: sequence),
    );
    await port.snapshot();
    sequence = 2;
    await expectLater(port.snapshot(), throwsStateError);
  });

  test('wire type and protocol drift are rejected', () async {
    for (final fields in [
      snapshot()..['protocolVersion'] = 2,
      snapshot()..['privateFilesAuthorized'] = 'true',
      snapshot()..['persistedReadGrantCount'] = -1,
    ]) {
      messenger.setMockMethodCallHandler(channel, (_) async => fields);
      await expectLater(port.snapshot(), throwsFormatException);
    }
  });

  test('active session must belong to the real registry', () async {
    final fields = snapshot();
    fields['browser'] = {
      'observed': true,
      'sessionIds': ['manual-tab'],
      'activeSessionId': 'invented',
    };
    messenger.setMockMethodCallHandler(channel, (_) async => fields);
    await expectLater(port.snapshot(), throwsFormatException);
  });

  test('missing host implementation is an explicit failure', () async {
    await expectLater(port.snapshot(), throwsA(isA<MissingPluginException>()));
  });

  test('native permission failure stays visible', () async {
    messenger.setMockMethodCallHandler(
      channel,
      (_) async => throw PlatformException(code: 'permission_denied'),
    );
    await expectLater(port.snapshot(), throwsA(isA<PlatformException>()));
  });
}
