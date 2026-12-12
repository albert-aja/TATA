import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/auth/auth_controller.dart';
import '../../core/network/api_error.dart';
import '../../core/network/models.dart';
import '../../core/providers.dart';

class WoConsumeScrapScreen extends ConsumerStatefulWidget {
  const WoConsumeScrapScreen({super.key, required this.workOrder, required this.mode});
  final WorkOrderDetail workOrder;
  final String mode; // 'consume' | 'scrap'

  @override
  ConsumerState<WoConsumeScrapScreen> createState() => _WoConsumeScrapScreenState();
}

class _WoConsumeScrapScreenState extends ConsumerState<WoConsumeScrapScreen> {
  final _qty = TextEditingController();
  final _reason = TextEditingController();
  final _lotId = TextEditingController();
  late int _lineNo;
  String? _error;

  @override
  void initState() {
    super.initState();
    final reqs = widget.workOrder.requirements;
    final withWip = reqs.where((r) => r.wipQty > 0).toList();
    _lineNo = withWip.isNotEmpty ? withWip.first.lineNo : (reqs.isNotEmpty ? reqs.first.lineNo : 1);
  }

  @override
  void dispose() {
    _qty.dispose();
    _reason.dispose();
    _lotId.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    final qty = num.tryParse(_qty.text.trim().replaceAll(',', '.'));
    if (qty == null || qty <= 0) {
      setState(() => _error = 'Quantity must be above zero');
      return;
    }
    if (widget.mode == 'scrap' && _reason.text.trim().isEmpty) {
      setState(() => _error = 'Scrap reason is required');
      return;
    }
    final line = <String, dynamic>{
      'lineNo': _lineNo,
      'qty': qty,
      if (_lotId.text.trim().isNotEmpty) 'lotId': _lotId.text.trim(),
      if (widget.mode == 'scrap') 'reasonCode': _reason.text.trim(),
    };
    final queue = ref.read(queueProvider);
    await queue.enqueue(
      widget.mode == 'consume' ? 'wo.consume' : 'wo.scrap',
      {
        'woId': widget.workOrder.id,
        'woNo': widget.workOrder.no,
        'body': {'lines': [line]},
      },
    );
    try {
      await queue.drain();
    } on UnauthorizedError {
      await ref.read(authControllerProvider.notifier).onUnauthorized();
      return;
    }
    if (mounted) context.go('/queue');
  }

  @override
  Widget build(BuildContext context) {
    final isScrap = widget.mode == 'scrap';
    final reqs = widget.workOrder.requirements;
    final selected = reqs.where((r) => r.lineNo == _lineNo).firstOrNull;
    return Scaffold(
      appBar: AppBar(title: Text(isScrap ? 'Record scrap' : 'Record consumption')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          Text(widget.workOrder.no, style: Theme.of(context).textTheme.titleMedium),
          const SizedBox(height: 12),
          if (reqs.isNotEmpty)
            DropdownButtonFormField<int>(
              initialValue: _lineNo,
              decoration: const InputDecoration(labelText: 'Component requirement'),
              items: [
                for (final r in reqs)
                  DropdownMenuItem(
                    value: r.lineNo,
                    child: Text('${r.lineNo} · ${r.componentCode} (WIP ${r.wipQty} ${r.uom})'),
                  ),
              ],
              onChanged: (v) {
                if (v != null) setState(() => _lineNo = v);
              },
            ),
          const SizedBox(height: 12),
          TextField(
            controller: _qty,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            decoration: InputDecoration(labelText: 'Quantity (${selected?.uom ?? widget.workOrder.uom})'),
          ),
          if (isScrap) ...[
            const SizedBox(height: 12),
            TextField(controller: _reason, decoration: const InputDecoration(labelText: 'Scrap reason')),
          ],
          const SizedBox(height: 12),
          TextField(
            controller: _lotId,
            decoration: const InputDecoration(labelText: 'Lot ID (optional for lot-tracked component)'),
          ),
          if (_error != null) Padding(padding: const EdgeInsets.only(top: 12), child: Text(_error!)),
          const SizedBox(height: 16),
          FilledButton(
            onPressed: _submit,
            child: Text(isScrap ? 'Queue scrap' : 'Queue consumption'),
          ),
        ],
      ),
    );
  }
}
