import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/network/api_error.dart';
import '../../core/network/models.dart';
import '../../core/providers.dart';

class StockCountScreen extends ConsumerStatefulWidget {
  const StockCountScreen({super.key});

  @override
  ConsumerState<StockCountScreen> createState() => _StockCountScreenState();
}

class _StockCountScreenState extends ConsumerState<StockCountScreen> {
  List<StockCountSummaryRow> _counts = const [];
  StockCountDetailRow? _detail;
  final Map<int, TextEditingController> _qtyCtrls = {};
  String? _error;

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void dispose() {
    for (final c in _qtyCtrls.values) {
      c.dispose();
    }
    super.dispose();
  }

  Future<void> _load() async {
    try {
      final rows = await ref.read(apiProvider).stockCounts();
      if (mounted) setState(() => _counts = rows);
    } catch (e) {
      if (mounted) setState(() => _error = ApiError.from(e).message);
    }
  }

  Future<void> _openCount(String id) async {
    try {
      final d = await ref.read(apiProvider).stockCountDetail(id);
      for (final c in _qtyCtrls.values) {
        c.dispose();
      }
      _qtyCtrls.clear();
      for (final l in d.lines) {
        _qtyCtrls[l.lineNo] = TextEditingController(text: '${l.countedQty ?? l.systemQty}');
      }
      if (mounted) setState(() => _detail = d);
    } catch (e) {
      if (mounted) setState(() => _error = ApiError.from(e).message);
    }
  }

  Future<void> _saveLines() async {
    final d = _detail;
    if (d == null) return;
    final payloadLines = <Map<String, dynamic>>[];
    for (final l in d.lines) {
      final counted = double.tryParse(_qtyCtrls[l.lineNo]?.text.trim() ?? '');
      if (counted == null || counted < 0) {
        setState(() => _error = 'Invalid counted qty on line #${l.lineNo}');
        return;
      }
      payloadLines.add({
        'lineNo': l.lineNo,
        'itemId': l.itemId,
        'binId': l.binId,
        'lotId': l.lotId,
        'inventoryClass': l.inventoryClass,
        'countedQty': counted,
      });
    }
    final queue = ref.read(queueProvider);
    await queue.enqueue('count.lines', {
      'countId': d.id,
      'countNo': d.no,
      'lines': payloadLines,
    });
    await queue.drain();
    await _openCount(d.id);
  }

  Future<void> _submitCount() async {
    final d = _detail;
    if (d == null) return;
    final queue = ref.read(queueProvider);
    await queue.enqueue('count.submit', {'countId': d.id, 'countNo': d.no});
    await queue.drain();
    await _load();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('Stock counts')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          if (_error != null)
            Padding(
              padding: const EdgeInsets.only(bottom: 12),
              child: Text(_error!, style: TextStyle(color: Theme.of(context).colorScheme.error)),
            ),
          for (final c in _counts)
            Card(
              child: ListTile(
                title: Text('${c.no} · ${c.countType}'),
                subtitle: Text('${c.status} · ${c.lineCount} line(s)'),
                trailing: TextButton(onPressed: () => _openCount(c.id), child: const Text('Open')),
              ),
            ),
          if (_detail != null) ...[
            const SizedBox(height: 16),
            Text('${_detail!.no} (${_detail!.status})', style: Theme.of(context).textTheme.titleMedium),
            for (final l in _detail!.lines)
              Card(
                child: ListTile(
                  title: Text('#${l.lineNo} · ${l.itemCode}'),
                  subtitle: Text('System: ${l.systemQty} ${l.uom} · Variance: ${l.varianceQty ?? '-'}'),
                  trailing: SizedBox(
                    width: 90,
                    child: TextField(
                      controller: _qtyCtrls[l.lineNo],
                      keyboardType: const TextInputType.numberWithOptions(decimal: true),
                      decoration: const InputDecoration(labelText: 'Counted'),
                    ),
                  ),
                ),
              ),
            if (_detail!.status == 'OPEN')
              Row(
                children: [
                  Expanded(child: OutlinedButton(onPressed: _saveLines, child: const Text('Save counts'))),
                  const SizedBox(width: 8),
                  Expanded(child: FilledButton(onPressed: _submitCount, child: const Text('Submit count'))),
                ],
              ),
          ],
        ],
      ),
    );
  }
}
