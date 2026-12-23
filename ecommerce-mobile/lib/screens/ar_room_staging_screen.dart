import 'dart:math' as math;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import '../core/app_text.dart';
import '../core/currency_formatter.dart';
import '../models/ar_room_staging_model.dart';
import '../models/product_model.dart';
import '../providers/cart_provider.dart';

class ArRoomStagingScreen extends ConsumerStatefulWidget {
  final ProductSummary? initialProduct;

  const ArRoomStagingScreen({super.key, this.initialProduct});

  @override
  ConsumerState<ArRoomStagingScreen> createState() =>
      _ArRoomStagingScreenState();
}

class _ArRoomStagingScreenState extends ConsumerState<ArRoomStagingScreen> {
  String _activePresetCode = 'LIVING_SCANDI_SET';
  int _roomWidthCm = 400;
  int _roomDepthCm = 360;
  late List<StagedFurnitureItem> _items;
  String? _selectedId;
  String _viewMode = '3d'; // '3d' | '2d' | 'ar'
  double _orbitDeg = 32.0;
  bool _isAddingBundle = false;

  @override
  void initState() {
    super.initState();
    final preset = ArRoomStagingEngine.defaultPresets.first;
    _roomWidthCm = preset.recommendedRoomWidthCm;
    _roomDepthCm = preset.recommendedRoomDepthCm;
    _items = preset.items.map((e) => e.copyWith()).toList();
    if (widget.initialProduct != null) {
      final p = widget.initialProduct!;
      final info = ArModelInfo.forProduct(p);
      _items[0] = StagedFurnitureItem(
        instanceId: 'staged-initial-1',
        productId: p.id,
        variantId: p.id,
        name: p.name,
        furnitureType: info.furnitureType,
        widthCm: info.widthCm,
        depthCm: info.depthCm,
        heightCm: info.heightCm,
        xCm: 200,
        zCm: 75,
        rotationDeg: 0,
        colorHex: '#374151',
        colorName: 'Charcoal Grey',
        unitPrice: p.minPrice,
      );
    }
    _selectedId = _items.isNotEmpty ? _items.first.instanceId : null;
  }

  Color _parseHex(String hex) {
    final buffer = StringBuffer();
    if (hex.length == 6 || hex.length == 7) buffer.write('ff');
    buffer.write(hex.replaceFirst('#', ''));
    return Color(int.parse(buffer.toString(), radix: 16));
  }

  void _applyPreset(RoomSetPreset preset) {
    setState(() {
      _activePresetCode = preset.presetCode;
      _roomWidthCm = preset.recommendedRoomWidthCm;
      _roomDepthCm = preset.recommendedRoomDepthCm;
      _items = preset.items.map((e) => e.copyWith()).toList();
      _selectedId = _items.isNotEmpty ? _items.first.instanceId : null;
    });
  }

  void _updateSelected(StagedFurnitureItem Function(StagedFurnitureItem) fn) {
    if (_selectedId == null) return;
    setState(() {
      _items = _items
          .map((it) => it.instanceId == _selectedId ? fn(it) : it)
          .toList();
    });
  }

  void _autoArrange() {
    setState(() {
      _items = ArRoomStagingEngine.autoArrange(
        _items,
        _roomWidthCm,
        _roomDepthCm,
      );
    });
  }

  void _addTemplate(StagedFurnitureItem tpl) {
    final id = '${tpl.instanceId}-${DateTime.now().millisecondsSinceEpoch % 10000}';
    setState(() {
      _items = [
        ..._items,
        tpl.copyWith(
          instanceId: id,
          xCm: _roomWidthCm / 2.0,
          zCm: _roomDepthCm / 2.0,
        ),
      ];
      _selectedId = id;
    });
  }

  void _removeItem(String instanceId) {
    setState(() {
      _items = _items.where((it) => it.instanceId != instanceId).toList();
      if (_selectedId == instanceId) {
        _selectedId = _items.isNotEmpty ? _items.first.instanceId : null;
      }
    });
  }

  Future<void> _addBundleToCart() async {
    if (_items.isEmpty || _isAddingBundle) return;
    setState(() => _isAddingBundle = true);
    try {
      final cartNotifier = ref.read(cartProvider.notifier);
      for (final item in _items) {
        await cartNotifier.addToCart(
          ProductSummary(
            id: item.productId,
            name: item.name,
            code: item.productId.toUpperCase(),
            description: 'Paket Furnitur Studio AR',
            brandName: 'SMS Living',
            categoryName: 'Furniture & Living',
            minPrice: item.unitPrice,
            maxPrice: item.unitPrice,
            primaryImageUrl:
                'https://images.unsplash.com/photo-1555041469-a586c61ea9bc?auto=format&fit=crop&w=400&q=80',
            commercialAvailability: 'IN_STOCK',
            leadTimeDays: 1,
            inStockCount: 5,
          ),
          variantId: item.variantId,
        );
      }
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text(
              '${_items.length} item paket furnitur ditambahkan ke keranjang!',
            ),
            backgroundColor: const Color(0xFF059669),
          ),
        );
      }
    } finally {
      if (mounted) setState(() => _isAddingBundle = false);
    }
  }

  void _showAddFurnitureSheet() {
    showModalBottomSheet(
      context: context,
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(20)),
      ),
      builder: (ctx) => Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            const Text(
              'Tambah Furnitur ke Ruangan',
              style: TextStyle(fontSize: 15, fontWeight: FontWeight.bold),
            ),
            const SizedBox(height: 12),
            ...ArRoomStagingEngine.catalogTemplates.map(
              (tpl) => ListTile(
                dense: true,
                leading: CircleAvatar(
                  radius: 14,
                  backgroundColor: _parseHex(tpl.colorHex),
                ),
                title: Text(
                  tpl.name,
                  style: const TextStyle(
                    fontSize: 13,
                    fontWeight: FontWeight.w600,
                  ),
                ),
                subtitle: Text(
                  '${tpl.widthCm}×${tpl.depthCm}×${tpl.heightCm} cm • ${CurrencyFormatter.format(tpl.unitPrice)}',
                  style: const TextStyle(fontSize: 11),
                ),
                trailing: const Icon(Icons.add_circle_outline),
                onTap: () {
                  _addTemplate(tpl);
                  Navigator.pop(ctx);
                },
              ),
            ),
          ],
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final report = ArRoomStagingEngine.evaluate(
      _roomWidthCm,
      _roomDepthCm,
      _items,
    );
    final collidingIds = <String>{
      for (final c in report.collisions) ...[
        c.itemAInstanceId,
        c.itemBInstanceId,
      ],
      for (final b in report.boundaryViolations) b.instanceId,
    };

    StagedFurnitureItem? selected;
    for (final it in _items) {
      if (it.instanceId == _selectedId) {
        selected = it;
        break;
      }
    }

    return Scaffold(
      backgroundColor: const Color(0xFFF8FAFC),
      appBar: AppBar(
        title: Text(AppText.arRoomStagingTitle(context)),
        actions: [
          IconButton(
            icon: const Icon(Icons.auto_fix_high_outlined),
            tooltip: AppText.autoArrangeRoom(context),
            onPressed: _autoArrange,
          ),
          IconButton(
            icon: const Icon(Icons.add_box_outlined),
            tooltip: 'Tambah Furnitur',
            onPressed: _showAddFurnitureSheet,
          ),
        ],
      ),
      body: Column(
        children: [
          // Preset selector chips
          SizedBox(
            height: 48,
            child: ListView(
              scrollDirection: Axis.horizontal,
              padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 6),
              children: ArRoomStagingEngine.defaultPresets.map((preset) {
                final active = preset.presetCode == _activePresetCode;
                return Padding(
                  padding: const EdgeInsets.only(right: 8),
                  child: ChoiceChip(
                    label: Text(
                      '${preset.name} (-${preset.pricing.bundleDiscountPercent}%)',
                      style: const TextStyle(fontSize: 11),
                    ),
                    selected: active,
                    onSelected: (_) => _applyPreset(preset),
                  ),
                );
              }).toList(),
            ),
          ),

          // View mode bar
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 4),
            child: Row(
              children: [
                _modeChip('3d', '3D Ruangan', Icons.view_in_ar),
                const SizedBox(width: 6),
                _modeChip('2d', 'Denah 2D', Icons.grid_on),
                const SizedBox(width: 6),
                _modeChip('ar', 'Kamera AR', Icons.camera_alt_outlined),
                const Spacer(),
                Text(
                  '$_roomWidthCm×$_roomDepthCm cm • ${report.floorCoveragePercent}%',
                  style: TextStyle(
                    fontSize: 11,
                    fontWeight: FontWeight.w600,
                    color: Colors.grey.shade700,
                  ),
                ),
              ],
            ),
          ),

          // Unified 3D / 2D / AR Viewport
          Expanded(
            flex: 5,
            child: Container(
              margin: const EdgeInsets.symmetric(horizontal: 12, vertical: 4),
              decoration: BoxDecoration(
                color: Colors.white,
                borderRadius: BorderRadius.circular(18),
                border: Border.all(color: Colors.grey.shade200),
              ),
              clipBehavior: Clip.antiAlias,
              child: Stack(
                children: [
                  Positioned.fill(
                    child: _viewMode == 'ar'
                        ? Container(
                            color: const Color(0xFF0F172A),
                            child: Center(
                              child: Column(
                                mainAxisSize: MainAxisSize.min,
                                children: [
                                  const Icon(
                                    Icons.camera_alt,
                                    color: Color(0xFF10B981),
                                    size: 40,
                                  ),
                                  const SizedBox(height: 8),
                                  const Text(
                                    'Proyeksi AR Multi-Item Aktif',
                                    style: TextStyle(
                                      color: Colors.white,
                                      fontWeight: FontWeight.bold,
                                      fontSize: 13,
                                    ),
                                  ),
                                  const SizedBox(height: 4),
                                  Text(
                                    '${_items.length} furnitur • ${report.status}',
                                    style: const TextStyle(
                                      color: Colors.white70,
                                      fontSize: 11,
                                    ),
                                  ),
                                ],
                              ),
                            ),
                          )
                        : GestureDetector(
                            onPanUpdate: (details) {
                              if (_viewMode == '3d') {
                                setState(() {
                                  _orbitDeg =
                                      (_orbitDeg + details.delta.dx * 0.5) %
                                          360;
                                });
                              } else if (_viewMode == '2d' &&
                                  _selectedId != null) {
                                _updateSelected(
                                  (it) => it.copyWith(
                                    xCm: (it.xCm + details.delta.dx * 1.4)
                                        .roundToDouble(),
                                    zCm: (it.zCm + details.delta.dy * 1.4)
                                        .roundToDouble(),
                                  ),
                                );
                              }
                            },
                            child: CustomPaint(
                              painter: MultiItemRoomPainter(
                                roomWidthCm: _roomWidthCm,
                                roomDepthCm: _roomDepthCm,
                                items: _items,
                                collidingIds: collidingIds,
                                selectedId: _selectedId,
                                is2D: _viewMode == '2d',
                                orbitDeg: _orbitDeg,
                              ),
                              size: Size.infinite,
                            ),
                          ),
                  ),

                  // Status Pill
                  Positioned(
                    top: 10,
                    left: 10,
                    child: Container(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 10,
                        vertical: 5,
                      ),
                      decoration: BoxDecoration(
                        color: report.status == 'COLLISION'
                            ? const Color(0xFFE11D48)
                            : report.status == 'OUT_OF_BOUNDS'
                                ? const Color(0xFFD97706)
                                : const Color(0xFF059669),
                        borderRadius: BorderRadius.circular(20),
                      ),
                      child: Row(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          Icon(
                            report.valid
                                ? Icons.check_circle_outline
                                : Icons.warning_amber_rounded,
                            color: Colors.white,
                            size: 14,
                          ),
                          const SizedBox(width: 4),
                          Text(
                            report.valid
                                ? AppText.layoutOptimal(context)
                                : AppText.collisionDetected(context),
                            style: const TextStyle(
                              color: Colors.white,
                              fontSize: 11,
                              fontWeight: FontWeight.bold,
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ),

          // Collision warning banner + Auto-Arrange
          if (!report.valid)
            Container(
              margin: const EdgeInsets.symmetric(horizontal: 12, vertical: 4),
              padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
              decoration: BoxDecoration(
                color: const Color(0xFFFFF1F2),
                borderRadius: BorderRadius.circular(12),
                border: Border.all(color: const Color(0xFFFECDD3)),
              ),
              child: Row(
                children: [
                  Expanded(
                    child: Text(
                      report.collisions.isNotEmpty
                          ? '${report.collisions.first.itemAName} ↔ ${report.collisions.first.itemBName} (${report.collisions.first.overlapWidthCm}×${report.collisions.first.overlapDepthCm} cm)'
                          : 'Furnitur keluar batas dinding ruangan',
                      style: const TextStyle(
                        fontSize: 11,
                        fontWeight: FontWeight.w600,
                        color: Color(0xFF9F1239),
                      ),
                    ),
                  ),
                  TextButton(
                    onPressed: _autoArrange,
                    child: Text(
                      AppText.autoArrangeRoom(context),
                      style: const TextStyle(
                        fontSize: 11,
                        fontWeight: FontWeight.bold,
                      ),
                    ),
                  ),
                ],
              ),
            ),

          // Staged items horizontal strip + selected controls
          Expanded(
            flex: 4,
            child: SingleChildScrollView(
              padding: const EdgeInsets.fromLTRB(12, 4, 12, 12),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  SizedBox(
                    height: 62,
                    child: ListView.separated(
                      scrollDirection: Axis.horizontal,
                      itemCount: _items.length,
                      separatorBuilder: (_, _) => const SizedBox(width: 8),
                      itemBuilder: (ctx, i) {
                        final it = _items[i];
                        final isSel = it.instanceId == _selectedId;
                        final hasErr = collidingIds.contains(it.instanceId);
                        return GestureDetector(
                          onTap: () =>
                              setState(() => _selectedId = it.instanceId),
                          child: Container(
                            width: 170,
                            padding: const EdgeInsets.all(8),
                            decoration: BoxDecoration(
                              color: hasErr
                                  ? const Color(0xFFFFF1F2)
                                  : isSel
                                      ? const Color(0xFFEEF2FF)
                                      : Colors.white,
                              borderRadius: BorderRadius.circular(12),
                              border: Border.all(
                                color: hasErr
                                    ? const Color(0xFFE11D48)
                                    : isSel
                                        ? const Color(0xFF4F46E5)
                                        : Colors.grey.shade300,
                              ),
                            ),
                            child: Row(
                              children: [
                                CircleAvatar(
                                  radius: 10,
                                  backgroundColor: _parseHex(it.colorHex),
                                ),
                                const SizedBox(width: 8),
                                Expanded(
                                  child: Column(
                                    mainAxisAlignment: MainAxisAlignment.center,
                                    crossAxisAlignment:
                                        CrossAxisAlignment.start,
                                    children: [
                                      Text(
                                        it.name,
                                        maxLines: 1,
                                        overflow: TextOverflow.ellipsis,
                                        style: const TextStyle(
                                          fontSize: 11,
                                          fontWeight: FontWeight.bold,
                                        ),
                                      ),
                                      Text(
                                        '${it.widthCm}×${it.depthCm} cm • ${it.rotationDeg}°',
                                        style: TextStyle(
                                          fontSize: 10,
                                          color: Colors.grey.shade600,
                                        ),
                                      ),
                                    ],
                                  ),
                                ),
                                IconButton(
                                  icon: const Icon(Icons.close, size: 16),
                                  padding: EdgeInsets.zero,
                                  constraints: const BoxConstraints(),
                                  onPressed: () => _removeItem(it.instanceId),
                                ),
                              ],
                            ),
                          ),
                        );
                      },
                    ),
                  ),
                  if (selected != null) ...[
                    const SizedBox(height: 8),
                    Row(
                      children: [
                        OutlinedButton.icon(
                          onPressed: () => _updateSelected(
                            (it) => it.copyWith(
                              rotationDeg: (it.rotationDeg + 90) % 360,
                            ),
                          ),
                          icon: const Icon(Icons.rotate_right, size: 16),
                          label: const Text(
                            'Putar 90°',
                            style: TextStyle(fontSize: 11),
                          ),
                        ),
                        const SizedBox(width: 8),
                        OutlinedButton(
                          onPressed: () => _updateSelected(
                            (it) => it.copyWith(zCm: it.zCm + 30),
                          ),
                          child: const Text(
                            'Geser +Z',
                            style: TextStyle(fontSize: 11),
                          ),
                        ),
                        const SizedBox(width: 8),
                        OutlinedButton(
                          onPressed: () => _updateSelected(
                            (it) => it.copyWith(zCm: it.zCm - 30),
                          ),
                          child: const Text(
                            'Geser -Z',
                            style: TextStyle(fontSize: 11),
                          ),
                        ),
                      ],
                    ),
                  ],
                  const SizedBox(height: 10),
                  // Bundle summary & CTA
                  Container(
                    padding: const EdgeInsets.all(12),
                    decoration: BoxDecoration(
                      color: const Color(0xFFEEF2FF),
                      borderRadius: BorderRadius.circular(14),
                      border: Border.all(color: const Color(0xFFC7D2FE)),
                    ),
                    child: Column(
                      children: [
                        Row(
                          mainAxisAlignment: MainAxisAlignment.spaceBetween,
                          children: [
                            Text(
                              'Total Paket (${report.bundlePricing.itemCount} item • Hemat ${report.bundlePricing.bundleDiscountPercent}%)',
                              style: const TextStyle(
                                fontSize: 11,
                                fontWeight: FontWeight.w600,
                              ),
                            ),
                            Text(
                              CurrencyFormatter.format(
                                report.bundlePricing.bundleTotal,
                              ),
                              style: const TextStyle(
                                fontSize: 15,
                                fontWeight: FontWeight.bold,
                                color: Color(0xFF3730A3),
                              ),
                            ),
                          ],
                        ),
                        const SizedBox(height: 8),
                        SizedBox(
                          width: double.infinity,
                          child: ElevatedButton.icon(
                            onPressed: _items.isEmpty || _isAddingBundle
                                ? null
                                : _addBundleToCart,
                            icon: const Icon(Icons.shopping_cart_outlined),
                            label: Text(AppText.addBundleToCart(context)),
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }

  Widget _modeChip(String mode, String label, IconData icon) {
    final active = _viewMode == mode;
    return GestureDetector(
      onTap: () => setState(() => _viewMode = mode),
      child: Container(
        padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
        decoration: BoxDecoration(
          color: active ? const Color(0xFF0F172A) : Colors.white,
          borderRadius: BorderRadius.circular(10),
          border: Border.all(color: Colors.grey.shade300),
        ),
        child: Row(
          children: [
            Icon(
              icon,
              size: 14,
              color: active ? Colors.white : Colors.grey.shade700,
            ),
            const SizedBox(width: 4),
            Text(
              label,
              style: TextStyle(
                fontSize: 11,
                fontWeight: FontWeight.bold,
                color: active ? Colors.white : Colors.grey.shade800,
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class MultiItemRoomPainter extends CustomPainter {
  final int roomWidthCm;
  final int roomDepthCm;
  final List<StagedFurnitureItem> items;
  final Set<String> collidingIds;
  final String? selectedId;
  final bool is2D;
  final double orbitDeg;

  MultiItemRoomPainter({
    required this.roomWidthCm,
    required this.roomDepthCm,
    required this.items,
    required this.collidingIds,
    required this.selectedId,
    required this.is2D,
    required this.orbitDeg,
  });

  Color _parseHex(String hex) {
    final buffer = StringBuffer();
    if (hex.length == 6 || hex.length == 7) buffer.write('ff');
    buffer.write(hex.replaceFirst('#', ''));
    return Color(int.parse(buffer.toString(), radix: 16));
  }

  @override
  void paint(Canvas canvas, Size size) {
    if (is2D) {
      _paint2D(canvas, size);
    } else {
      _paint3D(canvas, size);
    }
  }

  void _paint2D(Canvas canvas, Size size) {
    const pad = 24.0;
    final scale = math.min(
      (size.width - pad * 2) / roomWidthCm,
      (size.height - pad * 2) / roomDepthCm,
    );
    final ox = (size.width - roomWidthCm * scale) / 2;
    final oz = (size.height - roomDepthCm * scale) / 2;

    canvas.drawRect(
      Rect.fromLTWH(ox, oz, roomWidthCm * scale, roomDepthCm * scale),
      Paint()..color = const Color(0xFFF8FAFC),
    );
    canvas.drawRect(
      Rect.fromLTWH(ox, oz, roomWidthCm * scale, roomDepthCm * scale),
      Paint()
        ..color = const Color(0xFF334155)
        ..style = PaintingStyle.stroke
        ..strokeWidth = 2,
    );

    for (final it in items) {
      final box = ArRoomStagingEngine.getBoundingBox(it);
      final rect = Rect.fromLTWH(
        ox + box.minX * scale,
        oz + box.minZ * scale,
        box.effectiveWidthCm * scale,
        box.effectiveDepthCm * scale,
      );
      final hasErr = collidingIds.contains(it.instanceId);
      final isSel = it.instanceId == selectedId;
      canvas.drawRect(
        rect,
        Paint()
          ..color = hasErr
              ? const Color(0x66E11D48)
              : _parseHex(it.colorHex).withValues(alpha: 0.78),
      );
      canvas.drawRect(
        rect,
        Paint()
          ..color = hasErr
              ? const Color(0xFFE11D48)
              : isSel
                  ? const Color(0xFF0284C7)
                  : const Color(0xFF1E293B)
          ..style = PaintingStyle.stroke
          ..strokeWidth = isSel || hasErr ? 2.2 : 1.0,
      );
    }
  }

  void _paint3D(Canvas canvas, Size size) {
    final rad = orbitDeg * math.pi / 180.0;
    final cosA = math.cos(rad);
    final sinA = math.sin(rad);
    final scale = math.min(
      size.width / (roomWidthCm * 1.45),
      size.height / (roomDepthCm * 1.65),
    );
    final originX = size.width / 2;
    final originY = size.height / 2 + 28;

    Offset project(double wx, double wy, double wz) {
      final cx = wx - roomWidthCm / 2;
      final cz = wz - roomDepthCm / 2;
      final rx = cx * cosA - cz * sinA;
      final rz = cx * sinA + cz * cosA;
      return Offset(
        originX + rx * scale,
        originY + rz * scale * 0.52 - wy * scale * 0.85,
      );
    }

    final floorPath = Path()
      ..moveTo(project(0, 0, 0).dx, project(0, 0, 0).dy)
      ..lineTo(project(roomWidthCm.toDouble(), 0, 0).dx,
          project(roomWidthCm.toDouble(), 0, 0).dy)
      ..lineTo(project(roomWidthCm.toDouble(), 0, roomDepthCm.toDouble()).dx,
          project(roomWidthCm.toDouble(), 0, roomDepthCm.toDouble()).dy)
      ..lineTo(project(0, 0, roomDepthCm.toDouble()).dx,
          project(0, 0, roomDepthCm.toDouble()).dy)
      ..close();

    canvas.drawPath(floorPath, Paint()..color = const Color(0xFFF1F5F9));
    canvas.drawPath(
      floorPath,
      Paint()
        ..color = const Color(0xFF64748B)
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1.5,
    );

    for (final it in items) {
      final box = ArRoomStagingEngine.getBoundingBox(it);
      final hasErr = collidingIds.contains(it.instanceId);
      final baseColor = hasErr ? const Color(0xFFE11D48) : _parseHex(it.colorHex);
      final h = it.heightCm.toDouble();

      final b0 = project(box.minX, 0, box.maxZ);
      final b1 = project(box.maxX, 0, box.maxZ);
      final t0 = project(box.minX, h, box.maxZ);
      final t1 = project(box.maxX, h, box.maxZ);
      final t2 = project(box.maxX, h, box.minZ);
      final t3 = project(box.minX, h, box.minZ);

      final front = Path()
        ..moveTo(b0.dx, b0.dy)
        ..lineTo(b1.dx, b1.dy)
        ..lineTo(t1.dx, t1.dy)
        ..lineTo(t0.dx, t0.dy)
        ..close();
      final top = Path()
        ..moveTo(t3.dx, t3.dy)
        ..lineTo(t2.dx, t2.dy)
        ..lineTo(t1.dx, t1.dy)
        ..lineTo(t0.dx, t0.dy)
        ..close();

      canvas.drawPath(front, Paint()..color = baseColor);
      canvas.drawPath(
        top,
        Paint()..color = Color.lerp(baseColor, Colors.white, 0.22)!,
      );
    }
  }

  @override
  bool shouldRepaint(covariant MultiItemRoomPainter oldDelegate) => true;
}
