import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/auth/auth_controller.dart';
import '../../core/network/api_error.dart';
import '../../core/network/models.dart';
import '../../core/providers.dart';

enum TraceBy { lotNo, serialNo, palletCode }

class TraceScreen extends ConsumerStatefulWidget {
  const TraceScreen({super.key, this.initialLotId, this.initialLotNo, this.initialSerialNo, this.initialPalletCode});
  final String? initialLotId;
  final String? initialLotNo;
  final String? initialSerialNo;
  final String? initialPalletCode;

  @override
  ConsumerState<TraceScreen> createState() => _TraceScreenState();
}

class _TraceScreenState extends ConsumerState<TraceScreen> {
  final _code = TextEditingController();
  TraceBy _by = TraceBy.lotNo;
  List<TraceEntry>? _results;
  bool _busy = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    if (widget.initialSerialNo != null && widget.initialSerialNo!.isNotEmpty) {
      _by = TraceBy.serialNo;
      _code.text = widget.initialSerialNo!;
      _search();
    } else if (widget.initialPalletCode != null && widget.initialPalletCode!.isNotEmpty) {
      _by = TraceBy.palletCode;
      _code.text = widget.initialPalletCode!;
      _search();
    } else if (widget.initialLotNo != null && widget.initialLotNo!.isNotEmpty) {
      _by = TraceBy.lotNo;
      _code.text = widget.initialLotNo!;
      _search();
    } else if (widget.initialLotId != null && widget.initialLotId!.isNotEmpty) {
      _search(explicitLotId: widget.initialLotId);
    }
  }

  @override
  void dispose() {
    _code.dispose();
    super.dispose();
  }

  Future<void> _search({String? scanned, String? explicitLotId}) async {
    final code = (scanned ?? _code.text).trim();
    if (explicitLotId == null && code.isEmpty) {
      setState(() => _error = 'Enter or scan a code');
      return;
    }
    if (scanned != null) _code.text = code;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final api = ref.read(apiProvider);
      final rows = await api.trace(
        lotId: explicitLotId,
        lotNo: explicitLotId == null && _by == TraceBy.lotNo ? code : null,
        serialNo: explicitLotId == null && _by == TraceBy.serialNo ? code : null,
        palletCode: explicitLotId == null && _by == TraceBy.palletCode ? code : null,
      );
      if (mounted) setState(() => _results = rows);
    } catch (e) {
      final err = ApiError.from(e);
      if (err is UnauthorizedError) {
        await ref.read(authControllerProvider.notifier).onUnauthorized();
        return;
      }
      if (mounted) setState(() => _error = err.message);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _scan() async {
    final code = await context.push<String>('/scan');
    if (code != null) await _search(scanned: code);
  }

  @override
  Widget build(BuildContext context) {
    final results = _results;
    return Scaffold(
      appBar: AppBar(title: const Text('Genealogy trace')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          Wrap(
            spacing: 8,
            children: [
              ChoiceChip(label: const Text('Lot'), selected: _by == TraceBy.lotNo, onSelected: (_) => setState(() => _by = TraceBy.lotNo)),
              ChoiceChip(label: const Text('Serial'), selected: _by == TraceBy.serialNo, onSelected: (_) => setState(() => _by = TraceBy.serialNo)),
              ChoiceChip(label: const Text('Pallet'), selected: _by == TraceBy.palletCode, onSelected: (_) => setState(() => _by = TraceBy.palletCode)),
            ],
          ),
          const SizedBox(height: 8),
          Row(children: [
            Expanded(
              child: TextField(
                controller: _code,
                decoration: const InputDecoration(labelText: 'Lot, serial or pallet code'),
                textInputAction: TextInputAction.search,
                onSubmitted: (_) => _search(),
              ),
            ),
            IconButton(tooltip: 'Scan', icon: const Icon(Icons.qr_code_scanner), onPressed: _scan),
          ]),
          const SizedBox(height: 12),
          FilledButton(onPressed: _busy ? null : () => _search(), child: const Text('Search')),
          if (_error != null) Padding(padding: const EdgeInsets.only(top: 12), child: Text(_error!)),
          if (results != null && results.isEmpty)
            const Padding(padding: EdgeInsets.only(top: 16), child: Text('No trace entries found')),
          if (results != null)
            for (final t in results)
              Card(
                child: ListTile(
                  title: Text(t.workOrderNo),
                  subtitle: Text([
                    '${t.role} · ${t.qty}',
                    for (final i in t.inputs) 'In: ${i.componentCode}${i.lotNo != null ? ' Lot ${i.lotNo}' : ''}',
                    for (final o in t.outputs)
                      'Out: ${o.itemCode}${o.lotNo != null ? ' Lot ${o.lotNo}' : ''}'
                      '${o.serials.isNotEmpty ? ' · Serials: ${o.serials.join(', ')}' : ''}'
                      '${o.pallets.isNotEmpty ? ' · Pallets: ${o.pallets.map((p) => p.code).join(', ')}' : ''}',
                  ].join('\n')),
                  onTap: () => context.push('/work-orders/${t.workOrderId}'),
                ),
              ),
        ],
      ),
    );
  }
}
