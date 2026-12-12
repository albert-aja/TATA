import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/auth/auth_controller.dart';
import '../../core/network/models.dart';
import '../../core/providers.dart';

/// Simplified, large-touch single-workstation operator screen. Every write uses the offline CommandQueue.
class StationScreen extends ConsumerStatefulWidget {
  const StationScreen({super.key, this.initialWorkstationId});
  final String? initialWorkstationId;

  @override
  ConsumerState<StationScreen> createState() => _StationScreenState();
}

class _StationScreenState extends ConsumerState<StationScreen> {
  final _qty = TextEditingController(text: '1');
  final _scrapReason = TextEditingController(text: 'PROCESS_DEFECT');
  List<WorkstationRow> _workstations = const [];
  String? _selectedWsId;
  StationView? _station;
  WorkOrderDetail? _activeDetail;
  int _pendingQueue = 0;
  String? _selectedDtCategory;
  bool _loading = true;
  String? _error;

  @override
  void initState() {
    super.initState();
    _selectedWsId = widget.initialWorkstationId;
    _loadInitial();
  }

  @override
  void dispose() {
    _qty.dispose();
    _scrapReason.dispose();
    super.dispose();
  }

  Future<void> _loadInitial() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final api = ref.read(apiProvider);
      final wsList = await api.workstations(active: true);
      final wsId = _selectedWsId ?? (wsList.isNotEmpty ? wsList.first.id : null);
      if (!mounted) return;
      _workstations = wsList;
      _selectedWsId = wsId;
      await _loadStation();
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _error = e.toString();
        _loading = false;
      });
    }
  }

  Future<void> _loadStation() async {
    final wsId = _selectedWsId;
    final queued = (await ref.read(queueProvider).list()).where((c) => c.status.name != 'done').length;
    if (wsId == null) {
      if (!mounted) return;
      setState(() {
        _station = null;
        _activeDetail = null;
        _pendingQueue = queued;
        _loading = false;
      });
      return;
    }
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final api = ref.read(apiProvider);
      final view = await api.stationView(wsId);
      WorkOrderDetail? detail;
      if (view.workOrders.isNotEmpty) {
        try {
          detail = await api.workOrder(view.workOrders.first.id);
        } catch (_) {
          detail = null;
        }
      }
      if (!mounted) return;
      setState(() {
        _station = view;
        _activeDetail = detail;
        _pendingQueue = queued;
        _selectedDtCategory ??= view.downtimeCategories.isNotEmpty ? view.downtimeCategories.first.code : null;
        _loading = false;
      });
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _error = e.toString();
        _pendingQueue = queued;
        _loading = false;
      });
    }
  }

  Future<void> _enqueueAndDrain(String type, Map<String, dynamic> payload, String label) async {
    final cmd = await ref.read(queueProvider).enqueue(type, payload);
    await ref.read(queueProvider).drain();
    if (!mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text('$label (${cmd.commandId.substring(0, 8)})')),
    );
    await _loadStation();
  }

  Future<void> _startWo(StationWorkOrder wo) => _enqueueAndDrain(
        'wo.start',
        {'woId': wo.id, 'woNo': wo.no},
        'Queued Start ${wo.no}',
      );

  Future<void> _completeWo(StationWorkOrder wo) => _enqueueAndDrain(
        'wo.complete',
        {'woId': wo.id, 'woNo': wo.no},
        'Queued Complete ${wo.no}',
      );

  Future<void> _recordOutput(StationWorkOrder wo) async {
    final qty = num.tryParse(_qty.text.trim());
    if (qty == null || qty <= 0) {
      setState(() => _error = 'Enter a valid output quantity');
      return;
    }
    final wh = wo.outputWarehouseId ?? _activeDetail?.outputWarehouseId;
    await _enqueueAndDrain(
      'wo.output',
      {
        'woId': wo.id,
        'woNo': wo.no,
        'body': {
          'qty': qty,
          if (wh != null && wh.isNotEmpty) 'warehouseId': wh,
        },
      },
      'Queued Output $qty ${wo.uom}',
    );
  }

  Future<void> _recordScrap(StationWorkOrder wo) async {
    final qty = num.tryParse(_qty.text.trim());
    if (qty == null || qty <= 0) {
      setState(() => _error = 'Enter a valid scrap quantity');
      return;
    }
    final req = _activeDetail?.requirements.firstOrNull;
    if (req == null) {
      setState(() => _error = 'No material requirement line available to scrap');
      return;
    }
    final reason = _scrapReason.text.trim().isEmpty ? 'PROCESS_DEFECT' : _scrapReason.text.trim();
    await _enqueueAndDrain(
      'wo.scrap',
      {
        'woId': wo.id,
        'woNo': wo.no,
        'body': {
          'lines': [
            {
              'lineNo': req.lineNo,
              'qty': qty,
              'reasonCode': reason,
            },
          ],
        },
      },
      'Queued Scrap $qty ${wo.uom}',
    );
  }

  Future<void> _toggleDowntime(StationView view) async {
    final open = view.openDowntime;
    if (open != null) {
      await _enqueueAndDrain(
        'downtime.stop',
        {'eventId': open.id, 'workstationCode': view.workstation.code, 'body': const <String, dynamic>{}},
        'Queued Stop Downtime',
      );
      return;
    }
    final cat = _selectedDtCategory ?? (view.downtimeCategories.isNotEmpty ? view.downtimeCategories.first.code : 'OTHER');
    final activeWo = view.workOrders.firstOrNull;
    await _enqueueAndDrain(
      'downtime.start',
      {
        'workstationCode': view.workstation.code,
        'body': {
          'workstationId': view.workstation.id,
          'categoryCode': cat,
          if (activeWo != null) 'woId': activeWo.id,
        },
      },
      'Queued Start Downtime ($cat)',
    );
  }

  @override
  Widget build(BuildContext context) {
    final me = ref.watch(authControllerProvider).me;
    final canExecute = me?.can('WO_EXECUTE') ?? false;
    final canDowntime = me?.can('DOWNTIME_RECORD') ?? false;
    final view = _station;
    final activeWo = view?.workOrders.firstOrNull;

    return Scaffold(
      appBar: AppBar(
        title: Text(view != null ? 'Station · ${view.workstation.code}' : 'Station mode'),
        actions: [
          TextButton.icon(
            onPressed: () => context.push('/queue').then((_) => _loadStation()),
            icon: const Icon(Icons.sync),
            label: Text('Queue ($_pendingQueue)'),
          ),
          IconButton(tooltip: 'Refresh', icon: const Icon(Icons.refresh), onPressed: _loadStation),
        ],
      ),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
          : ListView(
              padding: const EdgeInsets.all(16),
              children: [
                if (_workstations.isNotEmpty) ...[
                  DropdownButtonFormField<String>(
                    initialValue: _selectedWsId,
                    decoration: const InputDecoration(labelText: 'Workstation', border: OutlineInputBorder()),
                    items: [
                      for (final w in _workstations)
                        DropdownMenuItem(value: w.id, child: Text('${w.code} · ${w.name}')),
                    ],
                    onChanged: (v) {
                      setState(() => _selectedWsId = v);
                      _loadStation();
                    },
                  ),
                  const SizedBox(height: 12),
                ],
                if (_error != null)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 12),
                    child: Text(_error!, style: TextStyle(color: Theme.of(context).colorScheme.error)),
                  ),
                if (view == null)
                  const Center(child: Text('No workstation available'))
                else ...[
                  Card(
                    child: ListTile(
                      leading: const Icon(Icons.schedule),
                      title: Text(view.currentShift != null
                          ? 'Shift: ${view.currentShift!.code} · ${view.currentShift!.name}'
                          : 'No active scheduled shift'),
                      subtitle: view.currentShift != null
                          ? Text('${view.currentShift!.startTime} – ${view.currentShift!.endTime}')
                          : null,
                    ),
                  ),
                  const SizedBox(height: 12),
                  Card(
                    child: Padding(
                      padding: const EdgeInsets.all(16),
                      child: activeWo == null
                          ? const Text('No active work orders assigned to this workstation')
                          : Column(
                              crossAxisAlignment: CrossAxisAlignment.stretch,
                              children: [
                                Text(activeWo.no, style: Theme.of(context).textTheme.headlineSmall),
                                const SizedBox(height: 4),
                                Text('${activeWo.itemCode} · ${activeWo.itemName} (${activeWo.status})'),
                                const SizedBox(height: 8),
                                Text('Completed ${activeWo.completedBaseQty} / ${activeWo.plannedQty} ${activeWo.uom} · Scrap ${activeWo.scrapQty}'),
                                const SizedBox(height: 16),
                                if (canExecute) ...[
                                  Row(
                                    children: [
                                      if (activeWo.status == 'RELEASED')
                                        Expanded(
                                          child: SizedBox(
                                            height: 56,
                                            child: FilledButton.icon(
                                              onPressed: () => _startWo(activeWo),
                                              icon: const Icon(Icons.play_arrow),
                                              label: const Text('Start WO'),
                                            ),
                                          ),
                                        ),
                                      if (activeWo.status == 'IN_PROGRESS')
                                        Expanded(
                                          child: SizedBox(
                                            height: 56,
                                            child: FilledButton.icon(
                                              onPressed: () => _completeWo(activeWo),
                                              icon: const Icon(Icons.check_circle),
                                              label: const Text('Complete WO'),
                                            ),
                                          ),
                                        ),
                                    ],
                                  ),
                                  const SizedBox(height: 12),
                                  Row(
                                    children: [
                                      Expanded(
                                        child: TextField(
                                          controller: _qty,
                                          keyboardType: const TextInputType.numberWithOptions(decimal: true),
                                          decoration: InputDecoration(labelText: 'Qty (${activeWo.uom})', border: const OutlineInputBorder()),
                                        ),
                                      ),
                                      const SizedBox(width: 8),
                                      Expanded(
                                        child: TextField(
                                          controller: _scrapReason,
                                          decoration: const InputDecoration(labelText: 'Scrap code', border: OutlineInputBorder()),
                                        ),
                                      ),
                                    ],
                                  ),
                                  const SizedBox(height: 12),
                                  Row(
                                    children: [
                                      Expanded(
                                        child: SizedBox(
                                          height: 56,
                                          child: FilledButton.tonal(
                                            onPressed: activeWo.status == 'IN_PROGRESS' ? () => _recordOutput(activeWo) : null,
                                            child: const Text('Record Output'),
                                          ),
                                        ),
                                      ),
                                      const SizedBox(width: 12),
                                      Expanded(
                                        child: SizedBox(
                                          height: 56,
                                          child: OutlinedButton(
                                            onPressed: activeWo.status == 'IN_PROGRESS' ? () => _recordScrap(activeWo) : null,
                                            child: const Text('Record Scrap'),
                                          ),
                                        ),
                                      ),
                                    ],
                                  ),
                                ],
                              ],
                            ),
                    ),
                  ),
                  const SizedBox(height: 12),
                  Card(
                    child: Padding(
                      padding: const EdgeInsets.all(16),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.stretch,
                        children: [
                          Text(
                            view.openDowntime != null
                                ? 'DOWNTIME ACTIVE · ${view.openDowntime!.categoryCode}'
                                : 'Downtime control',
                            style: Theme.of(context).textTheme.titleMedium,
                          ),
                          const SizedBox(height: 12),
                          if (view.openDowntime == null && view.downtimeCategories.isNotEmpty) ...[
                            DropdownButtonFormField<String>(
                              initialValue: _selectedDtCategory,
                              decoration: const InputDecoration(labelText: 'Reason category', border: OutlineInputBorder()),
                              items: [
                                for (final c in view.downtimeCategories)
                                  DropdownMenuItem(value: c.code, child: Text('${c.code} · ${c.name}')),
                              ],
                              onChanged: (v) => setState(() => _selectedDtCategory = v),
                            ),
                            const SizedBox(height: 12),
                          ],
                          if (canDowntime)
                            SizedBox(
                              height: 60,
                              child: FilledButton.icon(
                                onPressed: () => _toggleDowntime(view),
                                icon: Icon(view.openDowntime != null ? Icons.play_circle : Icons.pause_circle),
                                label: Text(view.openDowntime != null ? 'Stop Downtime' : 'Start Downtime'),
                              ),
                            ),
                        ],
                      ),
                    ),
                  ),
                ],
              ],
            ),
    );
  }
}
