import 'package:uuid/uuid.dart';

import '../network/api_error.dart';
import 'command.dart';
import 'command_store.dart';

typedef CommandSender = Future<void> Function(Command command);

/// Offline command queue. Each command has a client `command_id` (idempotency key).
/// Retry on network/5xx with backoff; business errors (4xx) are REJECTED and kept for the user.
class CommandQueue {
  CommandQueue(this._store, this._sender, {DateTime Function()? clock, Uuid? uuid})
      : _now = clock ?? (() => DateTime.now().toUtc()),
        _uuid = uuid ?? const Uuid();

  static const backoff = [Duration(seconds: 30), Duration(minutes: 2), Duration(minutes: 10), Duration(hours: 1)];

  final CommandStore _store;
  final CommandSender _sender;
  final DateTime Function() _now;
  final Uuid _uuid;
  bool _draining = false;

  Future<void> init() => _store.resetSending();

  Future<List<Command>> list() => _store.all();

  Future<Command> enqueue(String type, Map<String, dynamic> payload) async {
    final c = Command(commandId: _uuid.v4(), type: type, payload: payload);
    await _store.insert(c);
    return c;
  }

  Future<void> discard(String commandId) => _store.delete(commandId);

  Future<void> clear() => _store.clear();

  /// Updates payload and resets attempts/error so the operator can edit and resend a REJECTED command (doc 08 §4).
  Future<void> updateAndRetry(String commandId, Map<String, dynamic> newPayload) async {
    final all = await _store.all();
    final found = all.where((c) => c.commandId == commandId).firstOrNull;
    if (found == null) return;
    found.payload
      ..clear()
      ..addAll(newPayload);
    found.status = CommandStatus.pending;
    found.attempts = 0;
    found.error = null;
    found.nextAttemptAt = DateTime.fromMillisecondsSinceEpoch(0, isUtc: true);
    await _store.update(found);
  }

  /// Send everything that is due. Only one drain runs at a time.
  /// Throws [UnauthorizedError] after leaving the command PENDING (caller signs out).
  Future<void> drain() async {
    if (_draining) return;
    _draining = true;
    try {
      for (final c in await _store.due(_now())) {
        c.status = CommandStatus.sending;
        await _store.update(c);
        try {
          await _sender(c);
          c.status = CommandStatus.done;
          c.error = null;
          await _store.update(c);
        } catch (e) {
          final err = ApiError.from(e);
          c.attempts += 1;
          c.error = err.message;
          if (err is UnauthorizedError) {
            c.status = CommandStatus.pending;
            await _store.update(c);
            throw err;
          } else if (err.retryable) {
            c.status = CommandStatus.pending;
            c.nextAttemptAt = _now().add(backoff[(c.attempts - 1).clamp(0, backoff.length - 1)]);
            await _store.update(c);
          } else {
            c.status = CommandStatus.rejected;
            await _store.update(c);
          }
        }
      }
    } finally {
      _draining = false;
    }
  }
}
