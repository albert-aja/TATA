import 'dart:math' as math;

class ItemBoundingBox {
  final double minX;
  final double maxX;
  final double minZ;
  final double maxZ;
  final double effectiveWidthCm;
  final double effectiveDepthCm;

  const ItemBoundingBox({
    required this.minX,
    required this.maxX,
    required this.minZ,
    required this.maxZ,
    required this.effectiveWidthCm,
    required this.effectiveDepthCm,
  });
}

class StagedFurnitureItem {
  final String instanceId;
  final String productId;
  final String variantId;
  final String name;
  final String furnitureType;
  final int widthCm;
  final int depthCm;
  final int heightCm;
  final double xCm;
  final double zCm;
  final int rotationDeg;
  final String colorHex;
  final String colorName;
  final double unitPrice;

  const StagedFurnitureItem({
    required this.instanceId,
    required this.productId,
    required this.variantId,
    required this.name,
    required this.furnitureType,
    required this.widthCm,
    required this.depthCm,
    required this.heightCm,
    required this.xCm,
    required this.zCm,
    required this.rotationDeg,
    required this.colorHex,
    required this.colorName,
    required this.unitPrice,
  });

  StagedFurnitureItem copyWith({
    String? instanceId,
    double? xCm,
    double? zCm,
    int? rotationDeg,
    String? colorHex,
    String? colorName,
  }) {
    return StagedFurnitureItem(
      instanceId: instanceId ?? this.instanceId,
      productId: productId,
      variantId: variantId,
      name: name,
      furnitureType: furnitureType,
      widthCm: widthCm,
      depthCm: depthCm,
      heightCm: heightCm,
      xCm: xCm ?? this.xCm,
      zCm: zCm ?? this.zCm,
      rotationDeg: rotationDeg ?? this.rotationDeg,
      colorHex: colorHex ?? this.colorHex,
      colorName: colorName ?? this.colorName,
      unitPrice: unitPrice,
    );
  }
}

class RoomSetPreset {
  final String presetCode;
  final String name;
  final String description;
  final String roomType;
  final int recommendedRoomWidthCm;
  final int recommendedRoomDepthCm;
  final List<StagedFurnitureItem> items;

  const RoomSetPreset({
    required this.presetCode,
    required this.name,
    required this.description,
    required this.roomType,
    required this.recommendedRoomWidthCm,
    required this.recommendedRoomDepthCm,
    required this.items,
  });

  BundlePricingSummary get pricing =>
      ArRoomStagingEngine.calculateBundlePricing(items);
}

class CollisionPair {
  final String itemAInstanceId;
  final String itemAName;
  final String itemBInstanceId;
  final String itemBName;
  final double overlapWidthCm;
  final double overlapDepthCm;
  final double overlapAreaCm2;

  const CollisionPair({
    required this.itemAInstanceId,
    required this.itemAName,
    required this.itemBInstanceId,
    required this.itemBName,
    required this.overlapWidthCm,
    required this.overlapDepthCm,
    required this.overlapAreaCm2,
  });
}

class BoundaryViolation {
  final String instanceId;
  final String itemName;
  final double overflowLeftCm;
  final double overflowRightCm;
  final double overflowTopCm;
  final double overflowBottomCm;

  const BoundaryViolation({
    required this.instanceId,
    required this.itemName,
    required this.overflowLeftCm,
    required this.overflowRightCm,
    required this.overflowTopCm,
    required this.overflowBottomCm,
  });
}

class BundlePricingSummary {
  final int itemCount;
  final double subtotal;
  final int bundleDiscountPercent;
  final double discountAmount;
  final double bundleTotal;

  const BundlePricingSummary({
    required this.itemCount,
    required this.subtotal,
    required this.bundleDiscountPercent,
    required this.discountAmount,
    required this.bundleTotal,
  });
}

class RoomStagingReport {
  final bool valid;
  final String status;
  final double roomAreaM2;
  final double occupiedAreaM2;
  final double floorCoveragePercent;
  final List<CollisionPair> collisions;
  final List<BoundaryViolation> boundaryViolations;
  final BundlePricingSummary bundlePricing;

  const RoomStagingReport({
    required this.valid,
    required this.status,
    required this.roomAreaM2,
    required this.occupiedAreaM2,
    required this.floorCoveragePercent,
    required this.collisions,
    required this.boundaryViolations,
    required this.bundlePricing,
  });
}

class ArRoomStagingEngine {
  static const double _epsilon = 0.01;

  static int resolveBundleDiscountPercent(int itemCount) {
    if (itemCount >= 4) return 12;
    if (itemCount == 3) return 8;
    if (itemCount == 2) return 5;
    return 0;
  }

  static BundlePricingSummary calculateBundlePricing(
    List<StagedFurnitureItem> items,
  ) {
    final subtotal = items.fold<double>(0, (sum, it) => sum + it.unitPrice);
    final pct = resolveBundleDiscountPercent(items.length);
    final discount = (subtotal * pct / 100.0).roundToDouble();
    return BundlePricingSummary(
      itemCount: items.length,
      subtotal: subtotal,
      bundleDiscountPercent: pct,
      discountAmount: discount,
      bundleTotal: subtotal - discount,
    );
  }

  static ItemBoundingBox getBoundingBox(StagedFurnitureItem item) {
    final rad = item.rotationDeg * math.pi / 180.0;
    final absCos = math.cos(rad).abs();
    final absSin = math.sin(rad).abs();
    final effW = item.widthCm * absCos + item.depthCm * absSin;
    final effD = item.widthCm * absSin + item.depthCm * absCos;
    return ItemBoundingBox(
      minX: item.xCm - effW / 2.0,
      maxX: item.xCm + effW / 2.0,
      minZ: item.zCm - effD / 2.0,
      maxZ: item.zCm + effD / 2.0,
      effectiveWidthCm: effW,
      effectiveDepthCm: effD,
    );
  }

  static RoomStagingReport evaluate(
    int roomWidthCm,
    int roomDepthCm,
    List<StagedFurnitureItem> items, {
    int minWalkwayCm = 30,
  }) {
    final safeW = math.max(100, roomWidthCm);
    final safeD = math.max(100, roomDepthCm);
    final boxes = items.map(getBoundingBox).toList();
    final boundaryViolations = <BoundaryViolation>[];
    double occupiedAreaCm2 = 0;

    for (var i = 0; i < items.length; i++) {
      final item = items[i];
      final box = boxes[i];
      occupiedAreaCm2 += item.widthCm * item.depthCm;

      final left = math.max(0.0, -box.minX);
      final right = math.max(0.0, box.maxX - safeW);
      final top = math.max(0.0, -box.minZ);
      final bottom = math.max(0.0, box.maxZ - safeD);

      if (left > _epsilon ||
          right > _epsilon ||
          top > _epsilon ||
          bottom > _epsilon) {
        boundaryViolations.add(BoundaryViolation(
          instanceId: item.instanceId,
          itemName: item.name,
          overflowLeftCm: _round1(left),
          overflowRightCm: _round1(right),
          overflowTopCm: _round1(top),
          overflowBottomCm: _round1(bottom),
        ));
      }
    }

    final collisions = <CollisionPair>[];
    bool tight = false;

    for (var i = 0; i < items.length; i++) {
      for (var j = i + 1; j < items.length; j++) {
        final a = items[i];
        final b = items[j];
        final boxA = boxes[i];
        final boxB = boxes[j];

        final overlapW =
            math.min(boxA.maxX, boxB.maxX) - math.max(boxA.minX, boxB.minX);
        final overlapD =
            math.min(boxA.maxZ, boxB.maxZ) - math.max(boxA.minZ, boxB.minZ);

        if (overlapW > _epsilon && overlapD > _epsilon) {
          collisions.add(CollisionPair(
            itemAInstanceId: a.instanceId,
            itemAName: a.name,
            itemBInstanceId: b.instanceId,
            itemBName: b.name,
            overlapWidthCm: _round1(overlapW),
            overlapDepthCm: _round1(overlapD),
            overlapAreaCm2: _round1(overlapW * overlapD),
          ));
        } else if (minWalkwayCm > 0) {
          final gapX = math.max(
            0.0,
            math.max(boxA.minX - boxB.maxX, boxB.minX - boxA.maxX),
          );
          final gapZ = math.max(
            0.0,
            math.max(boxA.minZ - boxB.maxZ, boxB.minZ - boxA.maxZ),
          );
          final dist = math.sqrt(gapX * gapX + gapZ * gapZ);
          if (dist < minWalkwayCm - _epsilon) {
            tight = true;
          }
        }
      }
    }

    final roomAreaCm2 = (safeW * safeD).toDouble();
    final roomAreaM2 = _round2(roomAreaCm2 / 10000.0);
    final occupiedAreaM2 = _round2(occupiedAreaCm2 / 10000.0);
    final coverage =
        roomAreaCm2 > 0 ? _round1((occupiedAreaCm2 / roomAreaCm2) * 100.0) : 0.0;

    final valid = collisions.isEmpty && boundaryViolations.isEmpty;
    final String status;
    if (collisions.isNotEmpty) {
      status = 'COLLISION';
    } else if (boundaryViolations.isNotEmpty) {
      status = 'OUT_OF_BOUNDS';
    } else if (tight || coverage > 65.0) {
      status = 'TIGHT';
    } else {
      status = 'OPTIMAL';
    }

    return RoomStagingReport(
      valid: valid,
      status: status,
      roomAreaM2: roomAreaM2,
      occupiedAreaM2: occupiedAreaM2,
      floorCoveragePercent: coverage,
      collisions: collisions,
      boundaryViolations: boundaryViolations,
      bundlePricing: calculateBundlePricing(items),
    );
  }

  static List<StagedFurnitureItem> autoArrange(
    List<StagedFurnitureItem> items,
    int roomWidthCm,
    int roomDepthCm, {
    int gapCm = 40,
  }) {
    final safeW = math.max(100, roomWidthCm).toDouble();
    final safeD = math.max(100, roomDepthCm).toDouble();
    const margin = 20.0;

    double cursorX = margin;
    double cursorZ = margin;
    double rowMaxD = 0;

    return items.map((item) {
      final box = getBoundingBox(item);
      final w = box.effectiveWidthCm;
      final d = box.effectiveDepthCm;

      if (cursorX + w + margin > safeW && cursorX > margin) {
        cursorX = margin;
        cursorZ += rowMaxD + gapCm;
        rowMaxD = 0;
      }

      final x = (cursorX + w / 2)
          .clamp(w / 2 + margin, math.max(w / 2, safeW - w / 2))
          .roundToDouble();
      final z = (cursorZ + d / 2)
          .clamp(d / 2 + margin, math.max(d / 2, safeD - d / 2))
          .roundToDouble();

      cursorX += w + gapCm;
      rowMaxD = math.max(rowMaxD, d);

      return item.copyWith(xCm: x, zCm: z);
    }).toList();
  }

  static double _round1(double v) => (v * 10.0).round() / 10.0;
  static double _round2(double v) => (v * 100.0).round() / 100.0;

  static const List<StagedFurnitureItem> catalogTemplates = [
    StagedFurnitureItem(
      instanceId: 'tpl-sofa-3s',
      productId: 'prod-sofa-3s',
      variantId: 'var-sofa-3s-charcoal',
      name: 'Sofa 3-Seater Skandinavia',
      furnitureType: 'SOFA',
      widthCm: 210,
      depthCm: 90,
      heightCm: 85,
      xCm: 200,
      zCm: 75,
      rotationDeg: 0,
      colorHex: '#374151',
      colorName: 'Charcoal Grey',
      unitPrice: 4850000,
    ),
    StagedFurnitureItem(
      instanceId: 'tpl-coffee-table',
      productId: 'prod-coffee-table',
      variantId: 'var-coffee-oak',
      name: 'Meja Tamu Coffee Table Oak',
      furnitureType: 'COFFEE_TABLE',
      widthCm: 120,
      depthCm: 60,
      heightCm: 42,
      xCm: 200,
      zCm: 195,
      rotationDeg: 0,
      colorHex: '#B45309',
      colorName: 'Warm Oak',
      unitPrice: 1450000,
    ),
    StagedFurnitureItem(
      instanceId: 'tpl-credenza-tv',
      productId: 'prod-credenza-tv',
      variantId: 'var-credenza-walnut',
      name: 'Credenza Rak TV Minimalis 180cm',
      furnitureType: 'CREDENZA',
      widthCm: 180,
      depthCm: 45,
      heightCm: 65,
      xCm: 200,
      zCm: 310,
      rotationDeg: 0,
      colorHex: '#78350F',
      colorName: 'Walnut Solid',
      unitPrice: 2650000,
    ),
    StagedFurnitureItem(
      instanceId: 'tpl-armchair',
      productId: 'prod-armchair-1s',
      variantId: 'var-armchair-navy',
      name: 'Kursi Santai Armchair 1-Seater',
      furnitureType: 'ARMCHAIR',
      widthCm: 85,
      depthCm: 80,
      heightCm: 82,
      xCm: 200,
      zCm: 180,
      rotationDeg: 0,
      colorHex: '#1E3A8A',
      colorName: 'Navy Velvet',
      unitPrice: 2150000,
    ),
  ];

  static final List<RoomSetPreset> defaultPresets = [
    RoomSetPreset(
      presetCode: 'LIVING_SCANDI_SET',
      name: 'Paket Ruang Tamu 3 Item',
      description: 'Sofa 3-Seater + Coffee Table Oak + Credenza TV 180cm',
      roomType: 'LIVING_ROOM',
      recommendedRoomWidthCm: 400,
      recommendedRoomDepthCm: 360,
      items: [
        catalogTemplates[0].copyWith(instanceId: 'scandi-sofa-1'),
        catalogTemplates[1].copyWith(instanceId: 'scandi-table-1'),
        catalogTemplates[2].copyWith(instanceId: 'scandi-credenza-1'),
      ],
    ),
    RoomSetPreset(
      presetCode: 'LIVING_COMPACT_SET',
      name: 'Paket Ruang Tamu Kompak',
      description: 'Sofa 3-Seater + Coffee Table untuk ruangan 3.2m × 2.8m',
      roomType: 'LIVING_ROOM',
      recommendedRoomWidthCm: 320,
      recommendedRoomDepthCm: 280,
      items: [
        catalogTemplates[0].copyWith(
          instanceId: 'compact-sofa-1',
          xCm: 160,
          zCm: 75,
          colorHex: '#D6D3D1',
          colorName: 'Cream Boucle',
        ),
        catalogTemplates[1].copyWith(
          instanceId: 'compact-table-1',
          xCm: 160,
          zCm: 195,
        ),
      ],
    ),
  ];
}
