import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/auth/auth_controller.dart';
import '../../core/network/models.dart';
import '../../core/providers.dart';

/// Record and review workstation downtime; writes enqueue through the offline CommandQueue.
class DowntimeScreen extends ConsumerStatefulWidget {
  const DowntimeScreen({super.key});

  @override
  ConsumerState<DowntimeScreen> createState() => _DowntimeScreenState();
}

class _DowntimeScreenState extends ConsumerState<DowntimeScreen> {
  final _reason = TextEditingController();
  List<WorkstationRow> _workstations = const [];
  List<DowntimeCategory> _categories = const [];
  List<DowntimeEvent> _events = const [];
  String? _selectedWsId;
  String? _selectedCategory;
  bool _loading = true;
  String? _error;

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void dispose() {
    _reason.dispose();
    super.dispose();
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final api = ref.read(apiProvider);
      final results = await Future.wait([
        api.workstations(active: true),
        api.downtimeCategories(active: true),
        api.downtimeEvents(),
      ]);
      final ws = results[0] as List<WorkstationRow>;
      final cats = results[1] as List<DowntimeCategory>;
      final events = results[2] as List<DowntimeEvent>;
      if (!mounted) return;
      setState(() {
        _workstations = ws;
        _categories = cats;
        _events = events;
        _selectedWsId ??= ws.isNotEmpty ? ws.first.id : null;
        _selectedCategory ??= cats.isNotEmpty ? cats.first.code : null;
        _loading = false;
      });
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _error = e.toString();
        _loading = false;
      });
    }
  }

  Future<void> _start() async {
    final wsId = _selectedWsId;
    final cat = _selectedCategory;
    if (wsId == null || cat == null) return;
    final wsCode = _workstations.where((w) => w.id == wsId).map((w) => w.code).firstOrNull ?? wsId;
    final reasonText = _reason.text.trim();
    final cmd = await ref.read(queueProvider).enqueue('downtime.start', {
      'workstationCode': wsCode,
      'body': {
        'workstationId': wsId,
        'categoryCode': cat,
        if (reasonText.isNotEmpty) 'reason': reasonText,
      },
    });
    await ref.read(queueProvider).drain();
    if (!mounted) return;
    _reason.clear();
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text('Queued start downtime (${cmd.commandId.substring(0, 8)})')),
    );
    await _load();
  }

  Future<void> _stop(DowntimeEvent ev) async {
    final cmd = await ref.read(queueProvider).enqueue('downtime.stop', {
      'eventId': ev.id,
      'workstationCode': ev.workstationCode,
      'body': const <String, dynamic>{},
    });
    await ref.read(queueProvider).drain();
    if (!mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text('Queued stop downtime (${cmd.commandId.substring(0, 8)})')),
    );
    await _load();
  }

  @override
  Widget build(BuildContext context) {
    final canRecord = ref.watch(authControllerProvider).me?.can('DOWNTIME_RECORD') ?? false;
    return Scaffold(
      appBar: AppBar(
        title: const Text('Downtime'),
        actions: [
          IconButton(tooltip: 'Refresh', icon: const Icon(Icons.refresh), onPressed: _load),
        ],
      ),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
          : ListView(
              padding: const EdgeInsets.all(16),
              children: [
                if (_error != null)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 12),
                    child: Text(_error!, style: TextStyle(color: Theme.of(context).colorScheme.error)),
                  ),
                if (canRecord) ...[
                  Card(
                    child: Padding(
                      padding: const EdgeInsets.all(16),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.stretch,
                        children: [
                          Text('Record downtime', style: Theme.of(context).textTheme.titleMedium),
                          const SizedBox(height: 12),
                          DropdownButtonFormField<String>(
                            initialValue: _selectedWsId,
                            decoration: const InputDecoration(labelText: 'Workstation'),
                            items: [
                              for (final w in _workstations)
                                DropdownMenuItem(value: w.id, child: Text('${w.code} · ${w.name}')),
                            ],
                            onChanged: (v) => setState(() => _selectedWsId = v),
                          ),
                          const SizedBox(height: 12),
                          DropdownButtonFormField<String>(
                            initialValue: _selectedCategory,
                            decoration: const InputDecoration(labelText: 'Category'),
                            items: [
                              for (final c in _categories)
                                DropdownMenuItem(value: c.code, child: Text('${c.code} · ${c.name}')),
                            ],
                            onChanged: (v) => setState(() => _selectedCategory = v),
                          ),
                          const SizedBox(height: 12),
                          TextField(
                            controller: _reason,
                            decoration: const InputDecoration(labelText: 'Reason (optional)'),
                          ),
                          const SizedBox(height: 12),
                          FilledButton(
                            onPressed: _selectedWsId == null || _selectedCategory == null ? null : _start,
                            child: const Text('Start downtime'),
                          ),
                        ],
                      ),
                    ),
                  ),
                  const SizedBox(height: 16),
                ],
                Text('Recent events', style: Theme.of(context).textTheme.titleMedium),
                const SizedBox(height: 8),
                if (_events.isEmpty)
                  const Text('No downtime events recorded')
                else
                  for (final ev in _events)
                    Card(
                      child: ListTile(
                        title: Text('${ev.workstationCode} · ${ev.categoryCode}'),
                        subtitle: Text([
                          ev.isOpen ? 'OPEN' : '${ev.durationSeconds ?? 0}s',
                          if (ev.woNo != null) ev.woNo!,
                          if (ev.reason != null) ev.reason!,
                        ].join(' · ')),
                        trailing: canRecord && ev.isOpen
                            ? OutlinedButton(
                                onPressed: () => _stop(ev),
                                child: const Text('Stop'),
                              )
                            : null,
                      ),
                    ),
              ],
            ),
    );
  }
}
