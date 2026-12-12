import 'dart:async';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:pms_mobile/core/network/api_error.dart';
import 'package:pms_mobile/core/offline/command.dart';
import 'package:pms_mobile/core/offline/command_queue.dart';
import 'package:pms_mobile/core/offline/command_store.dart';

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

  test('FileCommandStore survives restart', () async {
    final dir = await Directory.systemTemp.createTemp('q');
    final file = File('${dir.path}/q.json');
    final s1 = FileCommandStore(file);
    await s1.insert(Command(commandId: 'a', type: 't', payload: {'k': 'v'}));
    final s2 = FileCommandStore(file);
    final loaded = (await s2.all()).single;
    expect(loaded.commandId, 'a');
    expect(loaded.payload['k'], 'v');
    await dir.delete(recursive: true);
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
