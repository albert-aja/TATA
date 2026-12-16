import 'command.dart';

/// Persistence for queued commands.
abstract class CommandStore {
  Future<void> insert(Command c);
  Future<void> update(Command c);
  Future<void> delete(String commandId);
  Future<List<Command>> all();
  Future<void> clear();

  /// Commands to send now: PENDING and `nextAttemptAt <= now`, oldest first.
  Future<List<Command>> due(DateTime now) async {
    final list = (await all())
        .where((c) => c.status == CommandStatus.pending && !c.nextAttemptAt.isAfter(now))
        .toList()
      ..sort((a, b) => a.createdAt.compareTo(b.createdAt));
    return list;
  }

  /// After an app restart nothing is really being sent: put SENDING back to PENDING.
  Future<void> resetSending() async {
    for (final c in await all()) {
      if (c.status == CommandStatus.sending) {
        c.status = CommandStatus.pending;
        await update(c);
      }
    }
  }
}

class InMemoryCommandStore extends CommandStore {
  final Map<String, Command> _items = {};

  @override
  Future<void> insert(Command c) async => _items[c.commandId] = c;

  @override
  Future<void> update(Command c) async => _items[c.commandId] = c;

  @override
  Future<void> delete(String commandId) async => _items.remove(commandId);

  @override
  Future<List<Command>> all() async => _items.values.toList();

  @override
  Future<void> clear() async => _items.clear();
}
