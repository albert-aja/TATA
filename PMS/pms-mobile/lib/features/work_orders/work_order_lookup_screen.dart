import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/auth/auth_controller.dart';
import '../../core/network/api_error.dart';
import '../../core/network/models.dart';
import '../../core/providers.dart';

class WorkOrderLookupScreen extends ConsumerStatefulWidget {
  const WorkOrderLookupScreen({super.key});

  @override
  ConsumerState<WorkOrderLookupScreen> createState() => _WorkOrderLookupScreenState();
}

class _WorkOrderLookupScreenState extends ConsumerState<WorkOrderLookupScreen> {
  final _query = TextEditingController();
  List<WorkOrderSummary> _items = const [];
  String _status = '';
  bool _busy = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    _search();
  }

  @override
  void dispose() {
    _query.dispose();
    super.dispose();
  }

  Future<void> _search({String? scanned, bool openOnExactMatch = false}) async {
    final q = (scanned ?? _query.text).trim();
    if (scanned != null) _query.text = q;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final res = await ref.read(apiProvider).workOrders(
            q: q.isEmpty ? null : q,
            status: _status.isEmpty ? null : _status,
          );
      if (!mounted) return;
      if (openOnExactMatch && q.isNotEmpty) {
        final exact = res.where((w) => w.no.toUpperCase() == q.toUpperCase()).toList();
        if (exact.length == 1) {
          context.push('/work-orders/${exact.first.id}');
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
    if (code != null) await _search(scanned: code, openOnExactMatch: true);
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('Work orders')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          Row(children: [
            Expanded(
              child: TextField(
                controller: _query,
                decoration: const InputDecoration(labelText: 'Work order no or item'),
                textInputAction: TextInputAction.search,
                onSubmitted: (_) => _search(),
              ),
            ),
            IconButton(tooltip: 'Scan', icon: const Icon(Icons.qr_code_scanner), onPressed: _scan),
          ]),
          const SizedBox(height: 8),
          Wrap(
            spacing: 8,
            children: [
              for (final s in const [('', 'ALL'), ('RELEASED', 'RELEASED'), ('IN_PROGRESS', 'IN PROGRESS'), ('COMPLETED', 'COMPLETED')])
                ChoiceChip(
                  label: Text(s.$2),
                  selected: _status == s.$1,
                  onSelected: (_) {
                    setState(() => _status = s.$1);
                    _search();
                  },
                ),
            ],
          ),
          const SizedBox(height: 12),
          FilledButton(onPressed: _busy ? null : () => _search(), child: const Text('Search')),
          if (_error != null) Padding(padding: const EdgeInsets.only(top: 12), child: Text(_error!)),
          const SizedBox(height: 12),
          if (!_busy && _error == null && _items.isEmpty)
            const Padding(padding: EdgeInsets.only(top: 12), child: Text('No work orders found')),
          for (final w in _items)
            Card(
              child: ListTile(
                title: Text(w.no),
                subtitle: Text('${w.itemCode} · ${w.plannedQty} ${w.uom} · ${w.status}'),
                trailing: const Icon(Icons.chevron_right),
                onTap: () => context.push('/work-orders/${w.id}'),
              ),
            ),
        ],
      ),
    );
  }
}
