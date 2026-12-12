import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/auth/auth_controller.dart';
import '../../core/network/api_error.dart';
import '../../core/providers.dart';
import '../adjustment/adjustment_screen.dart';
import 'lookup_service.dart';

class StockLookupScreen extends ConsumerStatefulWidget {
  const StockLookupScreen({super.key});

  @override
  ConsumerState<StockLookupScreen> createState() => _StockLookupScreenState();
}

class _StockLookupScreenState extends ConsumerState<StockLookupScreen> {
  final _code = TextEditingController();
  LookupResult? _result;
  String? _error;
  bool _busy = false;

  @override
  void dispose() {
    _code.dispose();
    super.dispose();
  }

  Future<void> _search([String? scanned]) async {
    final code = (scanned ?? _code.text).trim();
    if (code.isEmpty) {
      setState(() => _error = 'Enter or scan a code');
      return;
    }
    _code.text = code;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final r = await resolveCode(ref.read(apiProvider), code);
      if (mounted) setState(() => _result = r);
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
    if (code != null) await _search(code);
  }

  @override
  Widget build(BuildContext context) {
    final me = ref.watch(authControllerProvider).me;
    final result = _result;
    return Scaffold(
      appBar: AppBar(title: const Text('Stock lookup')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          Row(children: [
            Expanded(
              child: TextField(
                controller: _code,
                decoration: const InputDecoration(labelText: 'Item code, lot or serial'),
                textInputAction: TextInputAction.search,
                onSubmitted: (_) => _search(),
              ),
            ),
            IconButton(tooltip: 'Scan', icon: const Icon(Icons.qr_code_scanner), onPressed: _scan),
          ]),
          const SizedBox(height: 12),
          FilledButton(onPressed: _busy ? null : _search, child: const Text('Search')),
          if (_error != null) Padding(padding: const EdgeInsets.only(top: 12), child: Text(_error!)),
          if (result is NotFound) const Padding(padding: EdgeInsets.only(top: 12), child: Text('Not found')),
          if (result is Found) ...[
            const SizedBox(height: 16),
            Text(result.title, style: Theme.of(context).textTheme.titleLarge),
            Text(result.subtitle),
            const SizedBox(height: 8),
            if (result.stock.isEmpty) const Text('No stock on hand'),
            for (final s in result.stock)
              Card(
                child: ListTile(
                  title: Text('${s.qtyOnHand} ${s.baseUom} · ${s.inventoryClass}'),
                  subtitle: Text([
                    s.itemCode,
                    if (s.lotNo != null) 'Lot ${s.lotNo}',
                    if (s.qtyReserved > 0) 'Avail ${s.effectiveAvailable} (Res ${s.qtyReserved})',
                  ].join(' · ')),
                ),
              ),
            if (result.item != null && (me?.can('INV_ADJUST') ?? false))
              Padding(
                padding: const EdgeInsets.only(top: 8),
                child: OutlinedButton(
                  onPressed: () => context.push(
                    '/adjust',
                    extra: AdjustArgs(
                      itemId: result.item!.id,
                      itemCode: result.item!.code,
                      itemName: result.item!.name,
                      uom: result.item!.baseUom,
                      warehouseId: _warehouseFor(result, me!),
                    ),
                  ),
                  child: const Text('Adjust stock'),
                ),
              ),
          ],
        ],
      ),
    );
  }

  String? _warehouseFor(Found r, dynamic me) {
    final fromStock = r.stock.map((s) => s.warehouseId).whereType<String>().firstOrNull;
    if (fromStock != null) return fromStock;
    final grants = (me.grants as List).where((g) => g.scopeType == 'WAREHOUSE' && g.scopeId != null);
    return grants.isEmpty ? null : grants.first.scopeId as String;
  }
}
