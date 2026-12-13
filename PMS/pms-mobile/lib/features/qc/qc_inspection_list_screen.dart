import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/auth/auth_controller.dart';
import '../../core/network/api_error.dart';
import '../../core/network/models.dart';
import '../../core/providers.dart';

class QcInspectionListScreen extends ConsumerStatefulWidget {
  const QcInspectionListScreen({super.key});

  @override
  ConsumerState<QcInspectionListScreen> createState() => _QcInspectionListScreenState();
}

class _QcInspectionListScreenState extends ConsumerState<QcInspectionListScreen> {
  final _query = TextEditingController();
  List<QcInspectionSummary> _items = const [];
  String _status = 'PENDING';
  String _type = '';
  bool _busy = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void dispose() {
    _query.dispose();
    super.dispose();
  }

  Future<void> _load({String? scanned, bool openOnExactMatch = false}) async {
    if (scanned != null) _query.text = scanned.trim();
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final res = await ref.read(apiProvider).qcInspections(
            status: _status.isEmpty ? null : _status,
            type: _type.isEmpty ? null : _type,
          );
      if (!mounted) return;
      final q = _query.text.trim();
      if (openOnExactMatch && q.isNotEmpty) {
        final exact = res.where((i) => i.no.toUpperCase() == q.toUpperCase()).toList();
        if (exact.length == 1) {
          await context.push('/qc/inspections/${exact.first.id}');
          if (mounted) await _load();
          return;
        }
      }
      setState(() => _items = res);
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
    if (code != null) await _load(scanned: code, openOnExactMatch: true);
  }

  List<QcInspectionSummary> get _filtered {
    final q = _query.text.trim().toLowerCase();
    if (q.isEmpty) return _items;
    return _items.where((i) {
      return i.no.toLowerCase().contains(q) ||
          (i.itemCode?.toLowerCase().contains(q) ?? false) ||
          (i.itemName?.toLowerCase().contains(q) ?? false) ||
          (i.lotNo?.toLowerCase().contains(q) ?? false);
    }).toList();
  }

  @override
  Widget build(BuildContext context) {
    final rows = _filtered;
    return Scaffold(
      appBar: AppBar(
        title: const Text('Quality inspections'),
        actions: [
          IconButton(tooltip: 'Refresh', icon: const Icon(Icons.refresh), onPressed: _busy ? null : _load),
        ],
      ),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          Row(children: [
            Expanded(
              child: TextField(
                controller: _query,
                decoration: const InputDecoration(labelText: 'Search inspection no, item, or lot'),
                onChanged: (_) => setState(() {}),
              ),
            ),
            IconButton(tooltip: 'Scan', icon: const Icon(Icons.qr_code_scanner), onPressed: _scan),
          ]),
          const SizedBox(height: 12),
          Row(children: [
            Expanded(
              child: DropdownButtonFormField<String>(
                initialValue: _status,
                decoration: const InputDecoration(labelText: 'Status'),
                items: const [
                  DropdownMenuItem(value: '', child: Text('All statuses')),
                  DropdownMenuItem(value: 'PENDING', child: Text('PENDING')),
                  DropdownMenuItem(value: 'IN_PROGRESS', child: Text('IN_PROGRESS')),
                  DropdownMenuItem(value: 'PASSED', child: Text('PASSED')),
                  DropdownMenuItem(value: 'FAILED', child: Text('FAILED')),
                  DropdownMenuItem(value: 'CONDITIONAL', child: Text('CONDITIONAL')),
                ],
                onChanged: (v) {
                  setState(() => _status = v ?? '');
                  _load();
                },
              ),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: DropdownButtonFormField<String>(
                initialValue: _type,
                decoration: const InputDecoration(labelText: 'Type'),
                items: const [
                  DropdownMenuItem(value: '', child: Text('All types')),
                  DropdownMenuItem(value: 'INCOMING', child: Text('INCOMING')),
                  DropdownMenuItem(value: 'IN_PROCESS', child: Text('IN_PROCESS')),
                  DropdownMenuItem(value: 'FINAL', child: Text('FINAL')),
                ],
                onChanged: (v) {
                  setState(() => _type = v ?? '');
                  _load();
                },
              ),
            ),
          ]),
          const SizedBox(height: 12),
          if (_busy) const LinearProgressIndicator(),
          if (_error != null)
            Padding(
              padding: const EdgeInsets.only(top: 8),
              child: Text(_error!, style: TextStyle(color: Theme.of(context).colorScheme.error)),
            ),
          if (!_busy && rows.isEmpty)
            const Padding(
              padding: EdgeInsets.symmetric(vertical: 24),
              child: Center(child: Text('No matching inspections')),
            ),
          for (final item in rows)
            Card(
              child: ListTile(
                title: Text('${item.no} · ${item.inspectionType}'),
                subtitle: Text([
                  if (item.itemCode != null) '${item.itemCode} — ${item.itemName ?? ''}',
                  if (item.lotNo != null) 'Lot ${item.lotNo}',
                  'Status: ${item.status}',
                ].join('\n')),
                isThreeLine: item.itemCode != null && item.lotNo != null,
                trailing: const Icon(Icons.chevron_right),
                onTap: () async {
                  await context.push('/qc/inspections/${item.id}');
                  if (mounted) _load();
                },
              ),
            ),
        ],
      ),
    );
  }
}
