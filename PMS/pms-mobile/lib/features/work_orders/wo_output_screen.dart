import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/auth/auth_controller.dart';
import '../../core/network/api_error.dart';
import '../../core/network/models.dart';
import '../../core/providers.dart';

class WoOutputScreen extends ConsumerStatefulWidget {
  const WoOutputScreen({super.key, required this.workOrder});
  final WorkOrderDetail workOrder;

  @override
  ConsumerState<WoOutputScreen> createState() => _WoOutputScreenState();
}

class _WoOutputScreenState extends ConsumerState<WoOutputScreen> {
  final _qty = TextEditingController();
  final _lotNo = TextEditingController();
  final _serials = TextEditingController();
  final _warehouseId = TextEditingController();
  String? _error;

  @override
  void initState() {
    super.initState();
    _warehouseId.text = widget.workOrder.outputWarehouseId ?? '';
  }

  @override
  void dispose() {
    _qty.dispose();
    _lotNo.dispose();
    _serials.dispose();
    _warehouseId.dispose();
    super.dispose();
  }

  Future<void> _scanLot() async {
    final code = await context.push<String>('/scan');
    if (code != null) _lotNo.text = code.trim();
  }

  Future<void> _submit() async {
    final qty = num.tryParse(_qty.text.trim().replaceAll(',', '.'));
    if (qty == null || qty <= 0) {
      setState(() => _error = 'Quantity must be above zero');
      return;
    }
    final serials = _serials.text
        .split(RegExp(r'[,\n]'))
        .map((s) => s.trim())
        .where((s) => s.isNotEmpty)
        .toList();
    final body = <String, dynamic>{
      'qty': qty,
      if (_warehouseId.text.trim().isNotEmpty) 'warehouseId': _warehouseId.text.trim(),
      if (_lotNo.text.trim().isNotEmpty) 'lotNo': _lotNo.text.trim(),
      if (serials.isNotEmpty) 'serials': serials,
    };
    final queue = ref.read(queueProvider);
    await queue.enqueue('wo.output', {
      'woId': widget.workOrder.id,
      'woNo': widget.workOrder.no,
      'body': body,
    });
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
    final wo = widget.workOrder;
    return Scaffold(
      appBar: AppBar(title: const Text('Record output')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          Text('${wo.no} · ${wo.itemCode}', style: Theme.of(context).textTheme.titleMedium),
          const SizedBox(height: 12),
          TextField(
            controller: _qty,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            decoration: InputDecoration(labelText: 'Output quantity (${wo.uom})'),
          ),
          const SizedBox(height: 12),
          Row(children: [
            Expanded(
              child: TextField(
                controller: _lotNo,
                decoration: const InputDecoration(labelText: 'Lot number (optional)'),
              ),
            ),
            IconButton(tooltip: 'Scan lot', icon: const Icon(Icons.qr_code_scanner), onPressed: _scanLot),
          ]),
          const SizedBox(height: 12),
          TextField(
            controller: _serials,
            maxLines: 2,
            decoration: const InputDecoration(
              labelText: 'Serial numbers (optional, comma/newline)',
              helperText: 'Leave blank to auto-generate per item serial policy',
            ),
          ),
          const SizedBox(height: 12),
          TextField(
            controller: _warehouseId,
            decoration: const InputDecoration(labelText: 'Output warehouse ID'),
          ),
          if (_error != null) Padding(padding: const EdgeInsets.only(top: 12), child: Text(_error!)),
          const SizedBox(height: 16),
          FilledButton(onPressed: _submit, child: const Text('Queue output')),
        ],
      ),
    );
  }
}
