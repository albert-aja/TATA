import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/network/api_error.dart';
import '../../core/network/models.dart';
import '../../core/providers.dart';

class PutawayScreen extends ConsumerStatefulWidget {
  const PutawayScreen({super.key});

  @override
  ConsumerState<PutawayScreen> createState() => _PutawayScreenState();
}

class _PutawayScreenState extends ConsumerState<PutawayScreen> {
  final _palletSearchCtrl = TextEditingController();
  final _toBinCtrl = TextEditingController();
  List<PutawayTaskRow> _tasks = const [];
  List<PalletRow> _pallets = const [];
  PalletLabelPayload? _lastLabel;
  String? _error;

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void dispose() {
    _palletSearchCtrl.dispose();
    _toBinCtrl.dispose();
    super.dispose();
  }

  Future<void> _load() async {
    try {
      final api = ref.read(apiProvider);
      final tasks = await api.putawayTasks();
      final pallets = await api.pallets(code: _palletSearchCtrl.text.trim().isEmpty ? null : _palletSearchCtrl.text.trim());
      if (mounted) {
        setState(() {
          _tasks = tasks;
          _pallets = pallets;
          _error = null;
        });
      }
    } catch (e) {
      if (mounted) setState(() => _error = ApiError.from(e).message);
    }
  }

  Future<void> _completeTask(PutawayTaskRow t) async {
    final queue = ref.read(queueProvider);
    await queue.enqueue('putaway.complete', {'taskId': t.id, 'taskNo': t.no});
    await queue.drain();
    await _load();
  }

  Future<void> _createTask(PalletRow p) async {
    final binId = _toBinCtrl.text.trim();
    if (binId.isEmpty) {
      setState(() => _error = 'Enter target Bin ID first');
      return;
    }
    final queue = ref.read(queueProvider);
    await queue.enqueue('putaway.create', {
      'palletCode': p.code,
      'body': {'palletId': p.id, 'toBinId': binId},
    });
    await queue.drain();
    await _load();
  }

  Future<void> _requestLabel(PalletRow p) async {
    try {
      final label = await ref.read(apiProvider).printPalletLabel(p.id);
      if (mounted) setState(() => _lastLabel = label);
    } catch (e) {
      await ref.read(queueProvider).enqueue('pallet.label', {'palletId': p.id, 'palletCode': p.code, 'copies': 1});
      if (mounted) {
        setState(() => _error = 'Queued label request offline (${ApiError.from(e).message})');
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('Putaway & labels')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          if (_error != null)
            Padding(
              padding: const EdgeInsets.only(bottom: 12),
              child: Text(_error!, style: TextStyle(color: Theme.of(context).colorScheme.error)),
            ),
          if (_lastLabel != null)
            Card(
              color: Theme.of(context).colorScheme.secondaryContainer,
              child: ListTile(
                title: Text('Label ready: ${_lastLabel!.barcodeText}'),
                subtitle: Text('${_lastLabel!.human} · ${_lastLabel!.format} (${_lastLabel!.copies}x)'),
              ),
            ),
          Text('Open putaway tasks', style: Theme.of(context).textTheme.titleMedium),
          for (final t in _tasks)
            Card(
              child: Padding(
                padding: const EdgeInsets.all(12),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text('${t.no} · ${t.palletCode}', style: Theme.of(context).textTheme.titleSmall),
                    const SizedBox(height: 4),
                    Text('${t.status} · -> bin ${t.toBinId}'),
                    if (t.status == 'OPEN') ...[
                      const SizedBox(height: 8),
                      FilledButton(onPressed: () => _completeTask(t), child: const Text('Complete')),
                    ],
                  ],
                ),
              ),
            ),
          const SizedBox(height: 16),
          Text('Pallets', style: Theme.of(context).textTheme.titleMedium),
          TextField(
            controller: _palletSearchCtrl,
            decoration: InputDecoration(
              labelText: 'Filter pallet SSCC code',
              suffixIcon: IconButton(icon: const Icon(Icons.search), onPressed: _load),
            ),
          ),
          TextField(controller: _toBinCtrl, decoration: const InputDecoration(labelText: 'Destination Bin ID (for new task)')),
          const SizedBox(height: 8),
          for (final p in _pallets)
            Card(
              child: Padding(
                padding: const EdgeInsets.all(12),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(p.code, style: Theme.of(context).textTheme.titleSmall),
                    const SizedBox(height: 4),
                    Text('${p.status} · ${p.contentCount} item(s)'),
                    const SizedBox(height: 4),
                    Row(
                      children: [
                        TextButton(onPressed: () => _requestLabel(p), child: const Text('Print label')),
                        TextButton(onPressed: () => _createTask(p), child: const Text('Put away')),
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
