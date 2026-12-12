import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/auth/auth_controller.dart';
import '../../core/providers.dart';

class AdjustArgs {
  const AdjustArgs({
    required this.itemId,
    required this.itemCode,
    required this.itemName,
    required this.uom,
    this.warehouseId,
  });
  final String itemId;
  final String itemCode;
  final String itemName;
  final String uom;
  final String? warehouseId;
}

/// Creates a stock adjustment DRAFT through the offline queue. Stock only changes
/// after the server-side approval.
class AdjustmentScreen extends ConsumerStatefulWidget {
  const AdjustmentScreen({super.key, required this.args});
  final AdjustArgs args;

  @override
  ConsumerState<AdjustmentScreen> createState() => _AdjustmentScreenState();
}

class _AdjustmentScreenState extends ConsumerState<AdjustmentScreen> {
  final _qty = TextEditingController();
  final _reason = TextEditingController();
  String? _error;

  @override
  void dispose() {
    _qty.dispose();
    _reason.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    final qty = num.tryParse(_qty.text.trim().replaceAll(',', '.'));
    if (qty == null || qty == 0) {
      setState(() => _error = 'Quantity must be a number other than 0');
      return;
    }
    if (_reason.text.trim().isEmpty) {
      setState(() => _error = 'Reason is required');
      return;
    }
    final warehouseId = widget.args.warehouseId;
    if (warehouseId == null) {
      setState(() => _error = 'No warehouse for this item');
      return;
    }
    final queue = ref.read(queueProvider);
    await queue.enqueue('adjustment.create', {
      'warehouseId': warehouseId,
      'reason': _reason.text.trim(),
      'lines': [
        {'itemId': widget.args.itemId, 'qtyDelta': qty, 'uom': widget.args.uom},
      ],
    });
    if (!mounted) return;
    context.go('/queue');
  }

  @override
  Widget build(BuildContext context) {
    final canAdjust = ref.watch(authControllerProvider).me?.can('INV_ADJUST') ?? false;
    final a = widget.args;
    if (!canAdjust) {
      return Scaffold(appBar: AppBar(title: const Text('Adjust stock')), body: const Center(child: Text('Not allowed')));
    }
    return Scaffold(
      appBar: AppBar(title: const Text('Adjust stock')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          Text('${a.itemCode} · ${a.itemName}', style: Theme.of(context).textTheme.titleMedium),
          const SizedBox(height: 16),
          TextField(
            controller: _qty,
            keyboardType: const TextInputType.numberWithOptions(decimal: true, signed: true),
            decoration: InputDecoration(labelText: 'Quantity change (${a.uom}, + or -)'),
          ),
          const SizedBox(height: 12),
          TextField(controller: _reason, decoration: const InputDecoration(labelText: 'Reason')),
          if (_error != null) Padding(padding: const EdgeInsets.only(top: 12), child: Text(_error!)),
          const SizedBox(height: 16),
          FilledButton(onPressed: _submit, child: const Text('Save draft')),
        ],
      ),
    );
  }
}
