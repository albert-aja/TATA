import 'dart:convert';
import 'dart:io';

import 'command.dart';

/// Persistence for queued commands.
abstract class CommandStore {
  Future<void> insert(Command c);
  Future<void> update(Command c);
  Future<void> delete(String commandId);
  Future<List<Command>> all();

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
}

/// Survives app restarts: one JSON file, rewritten on every change.
/// Not encrypted yet (deferred, see README).
class FileCommandStore extends CommandStore {
  FileCommandStore(this._file);
  final File _file;
  Map<String, Command>? _cache;

  Future<Map<String, Command>> _load() async {
    if (_cache != null) return _cache!;
    final map = <String, Command>{};
    if (await _file.exists()) {
      final text = await _file.readAsString();
      if (text.trim().isNotEmpty) {
        for (final j in jsonDecode(text) as List) {
          final c = Command.fromJson(j as Map<String, dynamic>);
          map[c.commandId] = c;
        }
      }
    }
    return _cache = map;
  }

  Future<void> _save() async {
    final tmp = File('${_file.path}.tmp');
    await tmp.writeAsString(jsonEncode((_cache ?? {}).values.map((c) => c.toJson()).toList()));
    await tmp.rename(_file.path);
  }

  @override
  Future<void> insert(Command c) async {
    (await _load())[c.commandId] = c;
    await _save();
  }

  @override
  Future<void> update(Command c) => insert(c);

  @override
  Future<void> delete(String commandId) async {
    (await _load()).remove(commandId);
    await _save();
  }

  @override
  Future<List<Command>> all() async => (await _load()).values.toList();
}
