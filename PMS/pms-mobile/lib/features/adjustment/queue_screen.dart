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

  Future<void> _editAndResend(Command c) async {
    final jsonCtrl = TextEditingController(text: c.payload.entries.map((e) => '${e.key}=${e.value}').join('\n'));
    final updated = await showDialog<Map<String, dynamic>>(
      context: context,
      builder: (ctx) {
        final qtyCtrl = TextEditingController(text: '${c.payload['qtyDelta'] ?? c.payload['countedQty'] ?? ''}');
        final noteCtrl = TextEditingController(text: '${c.payload['reason'] ?? c.payload['note'] ?? ''}');
        return AlertDialog(
          title: const Text('Edit & resend'),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              if (c.error != null) Text(c.error!, style: TextStyle(color: Theme.of(ctx).colorScheme.error)),
              const SizedBox(height: 8),
              if (c.payload.containsKey('qtyDelta') || c.payload.containsKey('countedQty'))
                TextField(
                  controller: qtyCtrl,
                  decoration: const InputDecoration(labelText: 'Quantity'),
                  keyboardType: const TextInputType.numberWithOptions(decimal: true, signed: true),
                ),
              TextField(
                controller: noteCtrl,
                decoration: const InputDecoration(labelText: 'Reason / note'),
              ),
            ],
          ),
          actions: [
            TextButton(onPressed: () => Navigator.pop(ctx), child: const Text('Cancel')),
            FilledButton(
              onPressed: () {
                final next = Map<String, dynamic>.from(c.payload);
                final q = num.tryParse(qtyCtrl.text.trim());
                if (q != null && next.containsKey('qtyDelta')) next['qtyDelta'] = q;
                if (q != null && next.containsKey('countedQty')) next['countedQty'] = q;
                if (noteCtrl.text.trim().isNotEmpty) {
                  if (next.containsKey('reason')) {
                    next['reason'] = noteCtrl.text.trim();
                  } else {
                    next['note'] = noteCtrl.text.trim();
                  }
                }
                Navigator.pop(ctx, next);
              },
              child: const Text('Resend'),
            ),
          ],
        );
      },
    );
    jsonCtrl.dispose();
    if (updated != null) {
      await ref.read(queueProvider).updateAndRetry(c.commandId, updated);
      await _drain();
    }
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
                  Card(
                    margin: const EdgeInsets.symmetric(horizontal: 12, vertical: 4),
                    child: Padding(
                      padding: const EdgeInsets.all(12),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(c.type, style: Theme.of(context).textTheme.titleSmall),
                          const SizedBox(height: 4),
                          Text([
                            _label(c),
                            _statusLabel(c.status),
                            if (c.attempts > 0) 'tries ${c.attempts}',
                            if (c.error != null) c.error!,
                          ].where((s) => s.isNotEmpty).join(' · ')),
                          if (c.status == CommandStatus.rejected || c.status == CommandStatus.done)
                            Row(
                              mainAxisAlignment: MainAxisAlignment.end,
                              children: [
                                if (c.status == CommandStatus.rejected)
                                  TextButton(
                                    onPressed: () => _editAndResend(c),
                                    child: const Text('Edit & resend'),
                                  ),
                                TextButton(
                                  onPressed: () async {
                                    await ref.read(queueProvider).discard(c.commandId);
                                    await _reload();
                                  },
                                  child: const Text('Discard'),
                                ),
                              ],
                            ),
                        ],
                      ),
                    ),
                  ),
              ],
            ),
    );
  }

  static String _statusLabel(CommandStatus status) => switch (status) {
        CommandStatus.pending => 'Waiting to send',
        CommandStatus.sending => 'Sending',
        CommandStatus.done => 'Synchronized',
        CommandStatus.rejected => 'Rejected by server',
      };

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
        'receipt.create' => 'Create goods receipt draft',
        'receipt.post' => 'Post goods receipt · ${c.payload['receiptNo'] ?? ''}',
        'putaway.create' => 'Create putaway task · ${c.payload['palletCode'] ?? ''}',
        'putaway.complete' => 'Complete putaway · ${c.payload['taskNo'] ?? ''}',
        'pallet.label' => 'Print pallet label · ${c.payload['palletCode'] ?? ''}',
        'transfer.create' => 'Create internal transfer',
        'transfer.post' => 'Post transfer · ${c.payload['transferNo'] ?? ''}',
        'count.lines' => 'Save stock count · ${c.payload['countNo'] ?? ''}',
        'count.submit' => 'Submit stock count · ${c.payload['countNo'] ?? ''}',
        'approval.approve' => 'Approve ${c.payload['docNo'] ?? 'request'}',
        'approval.reject' => 'Reject ${c.payload['docNo'] ?? 'request'}',
        _ => c.type,
      };
}
