import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/network/api_error.dart';
import '../../core/network/models.dart';
import '../../core/providers.dart';

class TransferScreen extends ConsumerStatefulWidget {
  const TransferScreen({super.key});

  @override
  ConsumerState<TransferScreen> createState() => _TransferScreenState();
}

class _TransferScreenState extends ConsumerState<TransferScreen> {
  final _fromWhCtrl = TextEditingController();
  final _toWhCtrl = TextEditingController();
  final _itemIdCtrl = TextEditingController();
  final _qtyCtrl = TextEditingController(text: '1');
  final _uomCtrl = TextEditingController(text: 'KG');
  final _reasonCtrl = TextEditingController();
  List<TransferSummaryRow> _transfers = const [];
  String? _error;

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void dispose() {
    _fromWhCtrl.dispose();
    _toWhCtrl.dispose();
    _itemIdCtrl.dispose();
    _qtyCtrl.dispose();
    _uomCtrl.dispose();
    _reasonCtrl.dispose();
    super.dispose();
  }

  Future<void> _load() async {
    try {
      final rows = await ref.read(apiProvider).transfers();
      if (mounted) setState(() => _transfers = rows);
    } catch (e) {
      if (mounted) setState(() => _error = ApiError.from(e).message);
    }
  }

  Future<void> _createTransfer() async {
    final qty = double.tryParse(_qtyCtrl.text.trim());
    if (_fromWhCtrl.text.trim().isEmpty || _toWhCtrl.text.trim().isEmpty || _itemIdCtrl.text.trim().isEmpty || qty == null || qty <= 0) {
      setState(() => _error = 'Fill source warehouse, target warehouse, item ID, and positive qty');
      return;
    }
    final queue = ref.read(queueProvider);
    await queue.enqueue('transfer.create', {
      'body': {
        'fromWarehouseId': _fromWhCtrl.text.trim(),
        'toWarehouseId': _toWhCtrl.text.trim(),
        if (_reasonCtrl.text.trim().isNotEmpty) 'reason': _reasonCtrl.text.trim(),
        'lines': [
          {
            'itemId': _itemIdCtrl.text.trim(),
            'inventoryClass': 'RAW',
            'qty': qty,
            'uom': _uomCtrl.text.trim().isEmpty ? 'KG' : _uomCtrl.text.trim(),
          },
        ],
      },
    });
    await queue.drain();
    await _load();
  }

  Future<void> _postTransfer(TransferSummaryRow t) async {
    final queue = ref.read(queueProvider);
    await queue.enqueue('transfer.post', {'transferId': t.id, 'transferNo': t.no});
    await queue.drain();
    await _load();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('Internal transfers')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          if (_error != null)
            Padding(
              padding: const EdgeInsets.only(bottom: 12),
              child: Text(_error!, style: TextStyle(color: Theme.of(context).colorScheme.error)),
            ),
          Text('New transfer draft', style: Theme.of(context).textTheme.titleMedium),
          TextField(controller: _fromWhCtrl, decoration: const InputDecoration(labelText: 'From Warehouse ID')),
          TextField(controller: _toWhCtrl, decoration: const InputDecoration(labelText: 'To Warehouse ID')),
          TextField(controller: _itemIdCtrl, decoration: const InputDecoration(labelText: 'Item ID')),
          Row(
            children: [
              Expanded(
                child: TextField(
                  controller: _qtyCtrl,
                  decoration: const InputDecoration(labelText: 'Qty'),
                  keyboardType: const TextInputType.numberWithOptions(decimal: true),
                ),
              ),
              const SizedBox(width: 8),
              Expanded(child: TextField(controller: _uomCtrl, decoration: const InputDecoration(labelText: 'UoM'))),
            ],
          ),
          TextField(controller: _reasonCtrl, decoration: const InputDecoration(labelText: 'Reason (optional)')),
          const SizedBox(height: 8),
          FilledButton(onPressed: _createTransfer, child: const Text('Create transfer')),
          const SizedBox(height: 16),
          Text('Transfers', style: Theme.of(context).textTheme.titleMedium),
          for (final t in _transfers)
            Card(
              child: ListTile(
                title: Text(t.no),
                subtitle: Text('${t.status} · ${t.lineCount} line(s)'),
                trailing: t.status == 'DRAFT'
                    ? TextButton(onPressed: () => _postTransfer(t), child: const Text('Post'))
                    : null,
              ),
            ),
        ],
      ),
    );
  }
}
