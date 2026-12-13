import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/auth/auth_controller.dart';
import '../../core/network/api_error.dart';
import '../../core/offline/command.dart';
import '../../core/providers.dart';

/// Shows queued commands. Drains on open and on "Send now".
class QueueScreen extends ConsumerStatefulWidget {
  const QueueScreen({super.key});

  @override
  ConsumerState<QueueScreen> createState() => _QueueScreenState();
}

class _QueueScreenState extends ConsumerState<QueueScreen> {
  List<Command> _items = const [];

  @override
  void initState() {
    super.initState();
    _drain();
  }

  Future<void> _reload() async {
    final list = await ref.read(queueProvider).list()
      ..sort((a, b) => b.createdAt.compareTo(a.createdAt));
    if (mounted) setState(() => _items = list);
  }

  Future<void> _drain() async {
    await _reload();
    try {
      await ref.read(queueProvider).drain();
    } on UnauthorizedError {
      await ref.read(authControllerProvider.notifier).onUnauthorized();
      return;
    }
    await _reload();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('Offline queue'), actions: [
        IconButton(tooltip: 'Send now', icon: const Icon(Icons.sync), onPressed: _drain),
      ]),
      body: _items.isEmpty
          ? const Center(child: Text('Nothing queued'))
          : ListView(
              children: [
                for (final c in _items)
                  ListTile(
                    title: Text(c.type),
                    subtitle: Text([
                      _label(c),
                      c.status.name.toUpperCase(),
                      if (c.attempts > 0) 'tries ${c.attempts}',
                      if (c.error != null) c.error!,
                    ].where((s) => s.isNotEmpty).join(' · ')),
                    trailing: c.status == CommandStatus.rejected || c.status == CommandStatus.done
                        ? TextButton(
                            onPressed: () async {
                              await ref.read(queueProvider).discard(c.commandId);
                              await _reload();
                            },
                            child: const Text('Discard'),
                          )
                        : null,
                  ),
              ],
            ),
    );
  }

  static String _label(Command c) => switch (c.type) {
        'adjustment.create' => 'Stock adjustment draft',
        'wo.start' => 'Start ${c.payload['woNo'] ?? 'work order'}',
        'wo.complete' => 'Complete ${c.payload['woNo'] ?? 'work order'}',
        'wo.consume' => 'Consume material · ${c.payload['woNo'] ?? ''}',
        'wo.scrap' => 'Scrap material · ${c.payload['woNo'] ?? ''}',
        'wo.output' => 'Record output · ${c.payload['woNo'] ?? ''}',
        'wo.defect' => 'Record defect · ${c.payload['woNo'] ?? ''}',
        'downtime.start' => 'Start downtime · ${c.payload['workstationCode'] ?? ''}',
        'downtime.stop' => 'Stop downtime · ${c.payload['workstationCode'] ?? ''}',
        'qc.results' => 'Save QC results · ${c.payload['inspectionNo'] ?? ''}',
        'qc.defect' => 'Log QC defect · ${c.payload['inspectionNo'] ?? ''}',
        'qc.attachment' => 'Upload QC photo · ${c.payload['fileName'] ?? c.payload['inspectionNo'] ?? ''}',
        'qc.complete' => 'Complete QC · ${c.payload['inspectionNo'] ?? ''}',
        _ => c.type,
      };
}
