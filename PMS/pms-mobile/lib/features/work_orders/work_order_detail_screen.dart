import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/auth/auth_controller.dart';
import '../../core/network/api_error.dart';
import '../../core/network/models.dart';
import '../../core/providers.dart';

class WorkOrderDetailScreen extends ConsumerStatefulWidget {
  const WorkOrderDetailScreen({super.key, required this.woId});
  final String woId;

  @override
  ConsumerState<WorkOrderDetailScreen> createState() => _WorkOrderDetailScreenState();
}

class _WorkOrderDetailScreenState extends ConsumerState<WorkOrderDetailScreen> {
  WorkOrderDetail? _wo;
  Genealogy? _genealogy;
  List<WoDefect> _defects = const [];
  bool _loading = true;
  String? _error;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    final api = ref.read(apiProvider);
    try {
      final wo = await api.workOrder(widget.woId);
      final gen = await api.workOrderGenealogy(widget.woId);
      final defs = await api.workOrderDefects(widget.woId);
      if (mounted) {
        setState(() {
          _wo = wo;
          _genealogy = gen;
          _defects = defs;
        });
      }
    } catch (e) {
      final err = ApiError.from(e);
      if (err is UnauthorizedError) {
        await ref.read(authControllerProvider.notifier).onUnauthorized();
        return;
      }
      if (mounted) setState(() => _error = err.message);
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _enqueueSimple(String type) async {
    final wo = _wo;
    if (wo == null) return;
    final queue = ref.read(queueProvider);
    await queue.enqueue(type, {'woId': wo.id, 'woNo': wo.no});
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
    final me = ref.watch(authControllerProvider).me;
    final canExecute = me?.can('WO_EXECUTE') ?? false;
    final wo = _wo;

    return Scaffold(
      appBar: AppBar(
        title: Text(wo?.no ?? 'Work order'),
        actions: [
          IconButton(tooltip: 'Refresh', icon: const Icon(Icons.refresh), onPressed: _load),
        ],
      ),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
          : _error != null || wo == null
              ? Center(child: Text(_error ?? 'Work order not found'))
              : ListView(
                  padding: const EdgeInsets.all(16),
                  children: [
                    Text('${wo.itemCode} · ${wo.itemName}', style: Theme.of(context).textTheme.titleLarge),
                    const SizedBox(height: 4),
                    Text('${wo.plannedQty} ${wo.uom} · ${wo.status}'),
                    Text('Output: ${wo.completedBaseQty} / ${wo.plannedBaseQty} ${wo.uom}'),
                    if (canExecute && (wo.status == 'RELEASED' || wo.status == 'IN_PROGRESS')) ...[
                      const SizedBox(height: 12),
                      Wrap(
                        spacing: 8,
                        runSpacing: 8,
                        children: [
                          if (wo.status == 'RELEASED')
                            FilledButton(onPressed: () => _enqueueSimple('wo.start'), child: const Text('Start')),
                          OutlinedButton(
                            onPressed: () => context.push('/work-orders/${wo.id}/consume', extra: wo),
                            child: const Text('Consume'),
                          ),
                          OutlinedButton(
                            onPressed: () => context.push('/work-orders/${wo.id}/scrap', extra: wo),
                            child: const Text('Scrap'),
                          ),
                          OutlinedButton(
                            onPressed: () => context.push('/work-orders/${wo.id}/output', extra: wo),
                            child: const Text('Output'),
                          ),
                          OutlinedButton(
                            onPressed: () => context.push('/work-orders/${wo.id}/defect', extra: wo),
                            child: const Text('Defect'),
                          ),
                          if (wo.status == 'IN_PROGRESS')
                            FilledButton(onPressed: () => _enqueueSimple('wo.complete'), child: const Text('Complete')),
                        ],
                      ),
                    ],
                    if (wo.requirements.isNotEmpty) ...[
                      const SizedBox(height: 20),
                      Text('Requirements', style: Theme.of(context).textTheme.titleMedium),
                      for (final r in wo.requirements)
                        Card(
                          child: ListTile(
                            title: Text('${r.lineNo}. ${r.componentCode} · ${r.componentName}'),
                            subtitle: Text(
                              'Req ${r.requiredQty} ${r.uom} · Res ${r.reservedQty} · Iss ${r.issuedQty} · WIP ${r.wipQty}',
                            ),
                          ),
                        ),
                    ],
                    if (wo.operations.isNotEmpty) ...[
                      const SizedBox(height: 16),
                      Text('Operations', style: Theme.of(context).textTheme.titleMedium),
                      for (final op in wo.operations)
                        Card(
                          child: ListTile(
                            title: Text('${op.seq}. ${op.name}'),
                            subtitle: Text('${op.workstationCode ?? op.workstationType} · ${op.status}'),
                          ),
                        ),
                    ],
                    if (_genealogy != null && (_genealogy!.inputs.isNotEmpty || _genealogy!.outputs.isNotEmpty)) ...[
                      const SizedBox(height: 16),
                      Text('Genealogy', style: Theme.of(context).textTheme.titleMedium),
                      for (final i in _genealogy!.inputs)
                        Card(
                          child: ListTile(
                            title: Text('In: ${i.componentCode}${i.lotNo != null ? ' · Lot ${i.lotNo}' : ''}'),
                            subtitle: Text('Issued ${i.issuedQty} · Consumed ${i.consumedQty} · Scrapped ${i.scrappedQty}'),
                            onTap: i.lotNo != null ? () => context.push('/trace?lotNo=${Uri.encodeComponent(i.lotNo!)}') : null,
                          ),
                        ),
                      for (final o in _genealogy!.outputs)
                        Card(
                          child: ListTile(
                            title: Text('Out: ${o.itemCode}${o.lotNo != null ? ' · Lot ${o.lotNo}' : ''} (${o.qty})'),
                            subtitle: Text([
                              if (o.serials.isNotEmpty) 'Serials: ${o.serials.join(', ')}',
                              if (o.pallets.isNotEmpty) 'Pallets: ${o.pallets.map((p) => p.code).join(', ')}',
                            ].join('\n')),
                            onTap: o.lotNo != null ? () => context.push('/trace?lotNo=${Uri.encodeComponent(o.lotNo!)}') : null,
                          ),
                        ),
                    ],
                    if (_defects.isNotEmpty) ...[
                      const SizedBox(height: 16),
                      Text('Defects', style: Theme.of(context).textTheme.titleMedium),
                      for (final d in _defects)
                        Card(
                          child: ListTile(
                            title: Text('${d.docNo} · ${d.defectCode} (${d.severity})'),
                            subtitle: Text('${d.qty} ${d.uom}${d.lotNo != null ? ' · Lot ${d.lotNo}' : ''}${d.note != null ? ' · ${d.note}' : ''}'),
                          ),
                        ),
                    ],
                  ],
                ),
    );
  }
}
