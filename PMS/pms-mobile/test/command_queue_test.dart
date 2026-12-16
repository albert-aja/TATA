import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:pms_mobile/core/network/api_error.dart';
import 'package:pms_mobile/core/offline/command.dart';
import 'package:pms_mobile/core/offline/command_queue.dart';
import 'package:pms_mobile/core/offline/command_store.dart';
import 'package:pms_mobile/core/offline/encrypted_command_store.dart';

void main() {
  late InMemoryCommandStore store;
  late DateTime now;
  late List<String> sent;

  CommandQueue queue(CommandSender sender) => CommandQueue(store, sender, clock: () => now);

  setUp(() {
    store = InMemoryCommandStore();
    now = DateTime.utc(2026, 12, 12, 10);
    sent = [];
  });

  test('enqueue assigns a UUID command_id and PENDING', () async {
    final c = await queue((_) async {}).enqueue('t', {'a': 1});
    expect(c.commandId, matches(RegExp(r'^[0-9a-f-]{36}$')));
    expect(c.status, CommandStatus.pending);
  });

  test('drain success -> DONE', () async {
    final q = queue((c) async => sent.add(c.commandId));
    final c = await q.enqueue('t', {});
    await q.drain();
    expect(sent, [c.commandId]);
    expect((await store.all()).single.status, CommandStatus.done);
  });

  test('business error -> REJECTED with message, not retried', () async {
    var calls = 0;
    final q = queue((_) async {
      calls++;
      throw const BusinessError(422, 'Insufficient stock');
    });
    await q.enqueue('t', {});
    await q.drain();
    await q.drain();
    final c = (await store.all()).single;
    expect(c.status, CommandStatus.rejected);
    expect(c.error, 'Insufficient stock');
    expect(calls, 1);
  });

  test('network and server errors stay PENDING with backoff', () async {
    final q = queue((_) async => throw const NetworkError('No connection'));
    await q.enqueue('t', {});
    await q.drain();
    var c = (await store.all()).single;
    expect(c.status, CommandStatus.pending);
    expect(c.attempts, 1);
    expect(c.nextAttemptAt, now.add(const Duration(seconds: 30)));
    // not due yet -> no second attempt
    await q.drain();
    expect((await store.all()).single.attempts, 1);
    now = now.add(const Duration(seconds: 31));
    await q.drain();
    c = (await store.all()).single;
    expect(c.attempts, 2);
    expect(c.nextAttemptAt, now.add(const Duration(minutes: 2)));
  });

  test('unauthorized keeps command PENDING and rethrows', () async {
    final q = queue((_) async => throw const UnauthorizedError('expired'));
    await q.enqueue('t', {});
    await expectLater(q.drain(), throwsA(isA<UnauthorizedError>()));
    expect((await store.all()).single.status, CommandStatus.pending);
  });

  test('two concurrent drains send once', () async {
    final gate = Completer<void>();
    final q = queue((c) async {
      sent.add(c.commandId);
      await gate.future;
    });
    await q.enqueue('t', {});
    final a = q.drain();
    final b = q.drain();
    gate.complete();
    await Future.wait([a, b]);
    expect(sent.length, 1);
  });

  test('init resets SENDING to PENDING (app restarted mid-send)', () async {
    final c = Command(commandId: 'x', type: 't', payload: {}, status: CommandStatus.sending);
    await store.insert(c);
    await queue((_) async {}).init();
    expect((await store.all()).single.status, CommandStatus.pending);
  });

  test('EncryptedCommandStore persists AES-256-GCM ciphertext with unique nonces and no plaintext leakage', () async {
    final dir = await Directory.systemTemp.createTemp('enc_q');
    addTearDown(() => dir.delete(recursive: true));
    final file = File('${dir.path}/command_queue.enc');
    final keys = InMemoryQueueKeyStore();

    final s1 = EncryptedCommandStore(file, keys);
    await s1.insert(Command(
      commandId: 'cmd-secret-1',
      type: 'adjustment.create',
      payload: {'lotNo': 'SUPER_SECRET_LOT', 'qtyDelta': -5},
    ));
    final rawFirst = await file.readAsString();
    expect(rawFirst, isNot(contains('SUPER_SECRET_LOT')));
    expect(rawFirst, isNot(contains('cmd-secret-1')));
    expect(rawFirst, isNot(contains('adjustment.create')));

    final env1 = jsonDecode(rawFirst) as Map<String, dynamic>;
    expect(env1['v'], 1);
    expect(env1['alg'], 'AES-256-GCM');

    // Second save uses a fresh random nonce
    await s1.insert(Command(commandId: 'cmd-secret-2', type: 'wo.start', payload: {'woId': 'wo9'}));
    final env2 = jsonDecode(await file.readAsString()) as Map<String, dynamic>;
    expect(env2['nonce'], isNot(equals(env1['nonce'])));
    expect(env2['ct'], isNot(equals(env1['ct'])));

    // Survives restart when opened with same keystore
    final s2 = EncryptedCommandStore(file, keys);
    final loaded = await s2.all();
    expect(loaded.map((c) => c.commandId), containsAll(['cmd-secret-1', 'cmd-secret-2']));
    final firstLoaded = loaded.firstWhere((c) => c.commandId == 'cmd-secret-1');
    expect(firstLoaded.payload['lotNo'], 'SUPER_SECRET_LOT');
  });

  test('EncryptedCommandStore fails closed on tampered ciphertext or wrong key', () async {
    final dir = await Directory.systemTemp.createTemp('enc_tamper');
    addTearDown(() => dir.delete(recursive: true));
    final file = File('${dir.path}/command_queue.enc');
    final keys = InMemoryQueueKeyStore();

    final s1 = EncryptedCommandStore(file, keys);
    await s1.insert(Command(commandId: 'c1', type: 't', payload: {'k': 'v'}));

    // Wrong key -> CorruptedQueueException
    final wrongKeyStore = EncryptedCommandStore(file, InMemoryQueueKeyStore());
    await expectLater(wrongKeyStore.all(), throwsA(isA<CorruptedQueueException>()));

    // Tampered ciphertext -> CorruptedQueueException
    final env = jsonDecode(await file.readAsString()) as Map<String, dynamic>;
    final ctBytes = base64Decode(env['ct'] as String);
    ctBytes[0] = ctBytes[0] ^ 0xFF;
    env['ct'] = base64Encode(ctBytes);
    await file.writeAsString(jsonEncode(env));

    final sReload = EncryptedCommandStore(file, keys);
    await expectLater(sReload.all(), throwsA(isA<CorruptedQueueException>()));
  });

  test('EncryptedCommandStore migrates legacy plaintext queue, shreds legacy file, and clear() wipes all', () async {
    final dir = await Directory.systemTemp.createTemp('enc_migrate');
    addTearDown(() => dir.delete(recursive: true));
    final encFile = File('${dir.path}/command_queue.enc');
    final legacyFile = File('${dir.path}/command_queue.json');
    await legacyFile.writeAsString(jsonEncode([
      Command(commandId: 'legacy-1', type: 'wo.start', payload: {'woId': 'wo77'}).toJson(),
    ]));

    final keys = InMemoryQueueKeyStore();
    final storeEnc = EncryptedCommandStore(encFile, keys, legacyPlaintextFile: legacyFile);
    final loaded = await storeEnc.all();
    expect(loaded, hasLength(1));
    expect(loaded.single.commandId, 'legacy-1');
    expect(await legacyFile.exists(), isFalse);
    expect(await encFile.exists(), isTrue);
    expect(await encFile.readAsString(), isNot(contains('legacy-1')));

    // Reopen without legacy file to confirm encrypted copy persisted
    final reopened = EncryptedCommandStore(encFile, keys);
    expect((await reopened.all()).single.payload['woId'], 'wo77');

    // Clear wipes file, clears cache, and deletes key
    final oldKey = await keys.getOrCreateKey();
    await storeEnc.clear();
    expect(await encFile.exists(), isFalse);
    expect(await storeEnc.all(), isEmpty);
    expect(await EncryptedCommandStore(encFile, keys).all(), isEmpty);
    final newKey = await keys.getOrCreateKey();
    expect(newKey, isNot(equals(oldKey)));
  });

  test('WO commands reuse the same commandId across network retries and reject on 422 BusinessError', () async {
    final types = ['wo.start', 'wo.consume', 'wo.output', 'wo.scrap', 'wo.defect', 'wo.complete', 'downtime.start', 'downtime.stop'];
    for (final t in types) {
      store = InMemoryCommandStore();
      final seenKeys = <String>[];
      var attempt = 0;
      final q = queue((c) async {
        seenKeys.add(c.commandId);
        attempt++;
        if (attempt == 1) throw const NetworkError('No connection');
      });
      final cmd = await q.enqueue(t, {'woId': 'wo1'});
      await q.drain();
      expect((await store.all()).single.status, CommandStatus.pending);

      now = now.add(const Duration(seconds: 31));
      await q.drain();
      expect((await store.all()).single.status, CommandStatus.done);
      expect(seenKeys, [cmd.commandId, cmd.commandId]);
    }

    store = InMemoryCommandStore();
    var businessCalls = 0;
    final qBiz = queue((_) async {
      businessCalls++;
      throw const BusinessError(422, 'Lot is expired', code: 'LOT_EXPIRED');
    });
    await qBiz.enqueue('wo.consume', {'woId': 'wo1'});
    await qBiz.drain();
    await qBiz.drain();
    final c = (await store.all()).single;
    expect(c.status, CommandStatus.rejected);
    expect(c.error, 'Lot is expired');
    expect(businessCalls, 1);
  });
}
