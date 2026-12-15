import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/network/api_error.dart';
import '../../core/network/models.dart';
import '../../core/providers.dart';

class ReceiveScreen extends ConsumerStatefulWidget {
  const ReceiveScreen({super.key});

  @override
  ConsumerState<ReceiveScreen> createState() => _ReceiveScreenState();
}

class _ReceiveScreenState extends ConsumerState<ReceiveScreen> {
  final _poIdCtrl = TextEditingController();
  final _whIdCtrl = TextEditingController();
  final _qtyCtrl = TextEditingController(text: '1');
  final _lotCtrl = TextEditingController();
  PoReceivingView? _po;
  List<GoodsReceiptSummary> _receipts = const [];
  String? _error;
  bool _loading = false;

  @override
  void initState() {
    super.initState();
    _loadReceipts();
  }

  @override
  void dispose() {
    _poIdCtrl.dispose();
    _whIdCtrl.dispose();
    _qtyCtrl.dispose();
    _lotCtrl.dispose();
    super.dispose();
  }

  Future<void> _loadReceipts() async {
    setState(() => _loading = true);
    try {
      final rows = await ref.read(apiProvider).goodsReceipts();
      if (mounted) {
        setState(() {
          _receipts = rows;
          _loading = false;
        });
      }
    } catch (e) {
      if (mounted) {
        setState(() {
          _error = ApiError.from(e).message;
          _loading = false;
        });
      }
    }
  }

  Future<void> _loadPo() async {
    final poId = _poIdCtrl.text.trim();
    if (poId.isEmpty) return;
    setState(() {
      _error = null;
      _loading = true;
    });
    try {
      final view = await ref.read(apiProvider).poForReceiving(poId);
      if (mounted) {
        setState(() {
          _po = view;
          _loading = false;
        });
      }
    } catch (e) {
      if (mounted) {
        setState(() {
          _error = ApiError.from(e).message;
          _loading = false;
        });
      }
    }
  }

  Future<void> _queueReceipt(PoReceivingLine line) async {
    final whId = _whIdCtrl.text.trim();
    final qty = double.tryParse(_qtyCtrl.text.trim());
    if (whId.isEmpty || qty == null || qty <= 0) {
      setState(() => _error = 'Enter warehouse ID and positive qty');
      return;
    }
    final queue = ref.read(queueProvider);
    await queue.enqueue('receipt.create', {
      'body': {
        'warehouseId': whId,
        'poId': _po?.id,
        'supplierId': _po?.supplierId,
        'lines': [
          {
            'poLineId': line.id,
            'itemId': line.itemId,
            'qty': qty,
            'uom': line.baseUom,
            if (_lotCtrl.text.trim().isNotEmpty) 'lotNo': _lotCtrl.text.trim(),
          },
        ],
      },
    });
    await queue.drain();
    await _loadReceipts();
    if (mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Receipt submitted or queued for sync')),
      );
    }
  }

  Future<void> _postReceipt(GoodsReceiptSummary r) async {
    final queue = ref.read(queueProvider);
    await queue.enqueue('receipt.post', {'receiptId': r.id, 'receiptNo': r.no});
    await queue.drain();
    await _loadReceipts();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('Receive goods')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          if (_error != null)
            Padding(
              padding: const EdgeInsets.only(bottom: 12),
              child: Text(_error!, style: TextStyle(color: Theme.of(context).colorScheme.error)),
            ),
          TextField(
            controller: _poIdCtrl,
            decoration: const InputDecoration(labelText: 'Purchase Order ID'),
          ),
          const SizedBox(height: 8),
          FilledButton(onPressed: _loading ? null : _loadPo, child: const Text('Load PO lines')),
          if (_po != null) ...[
            const SizedBox(height: 16),
            Text('PO ${_po!.no} · ${_po!.supplierCode}', style: Theme.of(context).textTheme.titleMedium),
            const SizedBox(height: 8),
            TextField(controller: _whIdCtrl, decoration: const InputDecoration(labelText: 'Receiving Warehouse ID')),
            TextField(
              controller: _qtyCtrl,
              decoration: const InputDecoration(labelText: 'Receive Qty'),
              keyboardType: const TextInputType.numberWithOptions(decimal: true),
            ),
            TextField(controller: _lotCtrl, decoration: const InputDecoration(labelText: 'Lot No (optional)')),
            const SizedBox(height: 8),
            for (final line in _po!.lines)
              Card(
                child: ListTile(
                  title: Text('${line.itemCode} – ${line.itemName}'),
                  subtitle: Text('Open: ${line.openBase} ${line.baseUom}'),
                  trailing: TextButton(
                    onPressed: () => _queueReceipt(line),
                    child: const Text('Receive'),
                  ),
                ),
              ),
          ],
          const SizedBox(height: 16),
          Text('Recent receipts', style: Theme.of(context).textTheme.titleMedium),
          for (final r in _receipts)
            Card(
              child: ListTile(
                title: Text(r.no),
                subtitle: Text('${r.status} · ${r.lineCount} line(s)'),
                trailing: r.status == 'DRAFT'
                    ? TextButton(onPressed: () => _postReceipt(r), child: const Text('Post'))
                    : null,
              ),
            ),
        ],
      ),
    );
  }
}
