import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/network/api_error.dart';
import '../../core/network/models.dart';
import '../../core/providers.dart';

class ApprovalsScreen extends ConsumerStatefulWidget {
  const ApprovalsScreen({super.key});

  @override
  ConsumerState<ApprovalsScreen> createState() => _ApprovalsScreenState();
}

class _ApprovalsScreenState extends ConsumerState<ApprovalsScreen> {
  List<ApprovalInboxItem> _items = const [];
  bool _loading = true;
  String? _error;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final rows = await ref.read(apiProvider).approvalInbox();
      if (mounted) {
        setState(() {
          _items = rows;
          _loading = false;
        });
      }
    } catch (e) {
      if (mounted) {
        setState(() {
          _loading = false;
          _error = ApiError.from(e).message;
        });
      }
    }
  }

  Future<void> _decide(ApprovalInboxItem item, {required bool approve}) async {
    final submitted = await showDialog<String>(
      context: context,
      builder: (_) => _DecisionDialog(item: item, approve: approve),
    );
    if (submitted == null) return;

    final queue = ref.read(queueProvider);
    await queue.enqueue(
      approve ? 'approval.approve' : 'approval.reject',
      {
        'requestId': item.id,
        'docNo': item.docNo,
        if (approve && submitted.isNotEmpty) 'note': submitted,
        if (!approve) 'reason': submitted,
      },
    );
    await queue.drain();
    await _load();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('Approvals'),
        actions: [
          IconButton(tooltip: 'Refresh', icon: const Icon(Icons.refresh), onPressed: _load),
        ],
      ),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
          : ListView(
              padding: const EdgeInsets.all(12),
              children: [
                if (_error != null)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 8),
                    child: Text(_error!, style: TextStyle(color: Theme.of(context).colorScheme.error)),
                  ),
                if (_items.isEmpty)
                  const Center(
                    child: Padding(
                      padding: EdgeInsets.all(24),
                      child: Text('No pending approvals in your inbox.'),
                    ),
                  ),
                for (final item in _items)
                  Card(
                    child: Padding(
                      padding: const EdgeInsets.all(12),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text('${item.docType} · ${item.docNo}',
                              style: Theme.of(context).textTheme.titleMedium),
                          const SizedBox(height: 4),
                          Text(
                            '${item.activeStepName ?? 'Step ${item.currentStepNo}'} (${item.approvalsSoFar}/${item.minApprovals})',
                          ),
                          if (item.metrics.isNotEmpty) ...[
                            const SizedBox(height: 4),
                            Text(
                              item.metrics.entries.map((e) => '${e.key}: ${e.value}').join(' · '),
                              style: Theme.of(context).textTheme.bodySmall,
                            ),
                          ],
                          const SizedBox(height: 8),
                          Row(
                            children: [
                              Expanded(
                                child: OutlinedButton(
                                  onPressed: () => _decide(item, approve: false),
                                  child: const Text('Reject'),
                                ),
                              ),
                              const SizedBox(width: 8),
                              Expanded(
                                child: FilledButton(
                                  onPressed: () => _decide(item, approve: true),
                                  child: const Text('Approve'),
                                ),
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
}

class _DecisionDialog extends StatefulWidget {
  const _DecisionDialog({required this.item, required this.approve});
  final ApprovalInboxItem item;
  final bool approve;

  @override
  State<_DecisionDialog> createState() => _DecisionDialogState();
}

class _DecisionDialogState extends State<_DecisionDialog> {
  final _ctrl = TextEditingController();

  @override
  void dispose() {
    _ctrl.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final reasonValid = widget.approve || _ctrl.text.trim().isNotEmpty;
    return AlertDialog(
      title: Text(widget.approve ? 'Approve ${widget.item.docNo}' : 'Reject ${widget.item.docNo}'),
      content: TextField(
        controller: _ctrl,
        maxLines: 3,
        onChanged: (_) => setState(() {}),
        decoration: InputDecoration(
          labelText: widget.approve ? 'Note (optional)' : 'Rejection reason (required)',
        ),
      ),
      actions: [
        TextButton(onPressed: () => Navigator.pop(context), child: const Text('Cancel')),
        FilledButton(
          onPressed: reasonValid ? () => Navigator.pop(context, _ctrl.text.trim()) : null,
          child: Text(widget.approve ? 'Approve' : 'Reject'),
        ),
      ],
    );
  }
}
