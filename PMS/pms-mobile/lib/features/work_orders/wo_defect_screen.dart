import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/auth/auth_controller.dart';
import '../../core/network/api_error.dart';
import '../../core/network/models.dart';
import '../../core/providers.dart';

class WoDefectScreen extends ConsumerStatefulWidget {
  const WoDefectScreen({super.key, required this.workOrder});
  final WorkOrderDetail workOrder;

  @override
  ConsumerState<WoDefectScreen> createState() => _WoDefectScreenState();
}

class _WoDefectScreenState extends ConsumerState<WoDefectScreen> {
  final _defectCode = TextEditingController();
  final _qty = TextEditingController();
  final _lotNo = TextEditingController();
  final _note = TextEditingController();
  String _severity = 'MINOR';
  String? _error;

  @override
  void dispose() {
    _defectCode.dispose();
    _qty.dispose();
    _lotNo.dispose();
    _note.dispose();
    super.dispose();
  }

  Future<void> _scanLot() async {
    final code = await context.push<String>('/scan');
    if (code != null) _lotNo.text = code.trim();
  }

  Future<void> _submit() async {
    if (_defectCode.text.trim().isEmpty) {
      setState(() => _error = 'Defect code is required');
      return;
    }
    final qty = num.tryParse(_qty.text.trim().replaceAll(',', '.'));
    if (qty == null || qty <= 0) {
      setState(() => _error = 'Quantity must be above zero');
      return;
    }
    final body = <String, dynamic>{
      'defectCode': _defectCode.text.trim(),
      'severity': _severity,
      'qty': qty,
      if (_lotNo.text.trim().isNotEmpty) 'lotNo': _lotNo.text.trim(),
      if (_note.text.trim().isNotEmpty) 'note': _note.text.trim(),
    };
    final queue = ref.read(queueProvider);
    await queue.enqueue('wo.defect', {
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
      appBar: AppBar(title: const Text('Record defect')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          Text('${wo.no} · ${wo.itemCode}', style: Theme.of(context).textTheme.titleMedium),
          const SizedBox(height: 12),
          DropdownButtonFormField<String>(
            initialValue: _severity,
            decoration: const InputDecoration(labelText: 'Severity'),
            items: const [
              DropdownMenuItem(value: 'MINOR', child: Text('Minor')),
              DropdownMenuItem(value: 'MAJOR', child: Text('Major')),
              DropdownMenuItem(value: 'CRITICAL', child: Text('Critical')),
            ],
            onChanged: (v) {
              if (v != null) setState(() => _severity = v);
            },
          ),
          const SizedBox(height: 12),
          TextField(controller: _defectCode, decoration: const InputDecoration(labelText: 'Defect code')),
          const SizedBox(height: 12),
          TextField(
            controller: _qty,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            decoration: InputDecoration(labelText: 'Quantity (${wo.uom})'),
          ),
          const SizedBox(height: 12),
          Row(children: [
            Expanded(child: TextField(controller: _lotNo, decoration: const InputDecoration(labelText: 'Lot number (optional)'))),
            IconButton(tooltip: 'Scan lot', icon: const Icon(Icons.qr_code_scanner), onPressed: _scanLot),
          ]),
          const SizedBox(height: 12),
          TextField(controller: _note, maxLines: 2, decoration: const InputDecoration(labelText: 'Note (optional)')),
          if (_error != null) Padding(padding: const EdgeInsets.only(top: 12), child: Text(_error!)),
          const SizedBox(height: 16),
          FilledButton(onPressed: _submit, child: const Text('Queue defect')),
        ],
      ),
    );
  }
}
