import '../../core/network/models.dart';
import '../../core/network/pms_api.dart';

sealed class LookupResult {
  const LookupResult();
}

class NotFound extends LookupResult {
  const NotFound();
}

class Found extends LookupResult {
  const Found({required this.title, required this.subtitle, required this.stock, this.item});

  final String title;
  final String subtitle;
  final List<StockRow> stock;

  /// Set when the item is known, so an adjustment can be started.
  final ItemRow? item;
}

/// Resolve a scanned or typed code: serial number, then lot number, then item code.
/// Empty input returns [NotFound] without calling the server.
Future<LookupResult> resolveCode(PmsApi api, String raw) async {
  final code = raw.trim();
  if (code.isEmpty) return const NotFound();

  final serials = await api.serials(serialNo: code);
  final serial = serials.where((s) => s.serialNo.toLowerCase() == code.toLowerCase()).firstOrNull;
  if (serial != null) {
    final stock = await api.stock(itemId: serial.itemId, binId: serial.binId);
    return Found(
      title: 'Serial ${serial.serialNo}',
      subtitle: '${serial.itemCode} · ${serial.status ?? ''}',
      stock: stock,
      item: await _item(api, serial.itemCode),
    );
  }

  final lots = await api.lots();
  final lot = lots.where((l) => l.lotNo.toLowerCase() == code.toLowerCase()).firstOrNull;
  if (lot != null) {
    final stock = await api.stock(lotId: lot.id);
    return Found(
      title: 'Lot ${lot.lotNo}',
      subtitle: '${lot.itemCode} · ${lot.status ?? ''}',
      stock: stock,
      item: await _item(api, lot.itemCode),
    );
  }

  final item = await _item(api, code);
  if (item != null) {
    final stock = await api.stock(itemId: item.id);
    return Found(title: item.code, subtitle: item.name, stock: stock, item: item);
  }
  return const NotFound();
}

Future<ItemRow?> _item(PmsApi api, String code) async {
  final items = await api.items(query: code);
  return items.where((i) => i.code.toLowerCase() == code.toLowerCase()).firstOrNull;
}
