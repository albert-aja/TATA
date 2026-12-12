enum CommandStatus { pending, sending, done, rejected }

class Command {
  Command({
    required this.commandId,
    required this.type,
    required this.payload,
    this.status = CommandStatus.pending,
    this.attempts = 0,
    DateTime? nextAttemptAt,
    this.error,
    DateTime? createdAt,
  })  : nextAttemptAt = nextAttemptAt ?? DateTime.fromMillisecondsSinceEpoch(0, isUtc: true),
        createdAt = createdAt ?? DateTime.now().toUtc();

  final String commandId;
  final String type;
  final Map<String, dynamic> payload;
  CommandStatus status;
  int attempts;
  DateTime nextAttemptAt;
  String? error;
  final DateTime createdAt;

  Map<String, dynamic> toJson() => {
        'commandId': commandId,
        'type': type,
        'payload': payload,
        'status': status.name,
        'attempts': attempts,
        'nextAttemptAt': nextAttemptAt.toUtc().toIso8601String(),
        'error': error,
        'createdAt': createdAt.toUtc().toIso8601String(),
      };

  factory Command.fromJson(Map<String, dynamic> j) => Command(
        commandId: j['commandId'] as String,
        type: j['type'] as String,
        payload: Map<String, dynamic>.from(j['payload'] as Map),
        status: CommandStatus.values.byName(j['status'] as String),
        attempts: j['attempts'] as int,
        nextAttemptAt: DateTime.parse(j['nextAttemptAt'] as String),
        error: j['error'] as String?,
        createdAt: DateTime.parse(j['createdAt'] as String),
      );
}
