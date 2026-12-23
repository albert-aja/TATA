import type {
  BoundaryViolation,
  BundlePricingSummary,
  CollisionPair,
  RoomSetPreset,
  RoomStagingValidationResponse,
  StagedFurnitureItem,
} from '../types';

export interface ItemBoundingBox {
  minX: number;
  maxX: number;
  minZ: number;
  maxZ: number;
  effectiveWidthCm: number;
  effectiveDepthCm: number;
}

export interface FurnitureCatalogTemplate {
  templateId: string;
  productId: string;
  variantId: string;
  name: string;
  furnitureType: StagedFurnitureItem['furnitureType'];
  widthCm: number;
  depthCm: number;
  heightCm: number;
  colorHex: string;
  colorName: string;
  unitPrice: number;
}

export const STAGING_COLOR_SWATCHES: Array<{ name: string; hex: string }> = [
  { name: 'Charcoal Grey', hex: '#374151' },
  { name: 'Cream Boucle', hex: '#D6D3D1' },
  { name: 'Navy Velvet', hex: '#1E3A8A' },
  { name: 'Warm Oak', hex: '#B45309' },
  { name: 'Walnut Solid', hex: '#78350F' },
  { name: 'Sage Olive', hex: '#4D7C0F' },
];

export const STAGING_FURNITURE_CATALOG: FurnitureCatalogTemplate[] = [
  {
    templateId: 'tpl-sofa-3s',
    productId: 'prod-sofa-3s',
    variantId: 'var-sofa-3s-charcoal',
    name: 'Sofa 3-Seater Skandinavia',
    furnitureType: 'SOFA',
    widthCm: 210,
    depthCm: 90,
    heightCm: 85,
    colorHex: '#374151',
    colorName: 'Charcoal Grey',
    unitPrice: 4850000,
  },
  {
    templateId: 'tpl-coffee-table',
    productId: 'prod-coffee-table',
    variantId: 'var-coffee-oak',
    name: 'Meja Tamu Coffee Table Oak',
    furnitureType: 'COFFEE_TABLE',
    widthCm: 120,
    depthCm: 60,
    heightCm: 42,
    colorHex: '#B45309',
    colorName: 'Warm Oak',
    unitPrice: 1450000,
  },
  {
    templateId: 'tpl-credenza-tv',
    productId: 'prod-credenza-tv',
    variantId: 'var-credenza-walnut',
    name: 'Credenza Rak TV Minimalis 180cm',
    furnitureType: 'CREDENZA',
    widthCm: 180,
    depthCm: 45,
    heightCm: 65,
    colorHex: '#78350F',
    colorName: 'Walnut Solid',
    unitPrice: 2650000,
  },
  {
    templateId: 'tpl-armchair',
    productId: 'prod-armchair-1s',
    variantId: 'var-armchair-navy',
    name: 'Kursi Santai Armchair 1-Seater',
    furnitureType: 'ARMCHAIR',
    widthCm: 85,
    depthCm: 80,
    heightCm: 82,
    colorHex: '#1E3A8A',
    colorName: 'Navy Velvet',
    unitPrice: 2150000,
  },
  {
    templateId: 'tpl-dining-6s',
    productId: 'prod-dining-6s',
    variantId: 'var-dining-walnut',
    name: 'Set Meja Makan 6 Kursi Marmer',
    furnitureType: 'DINING_SET',
    widthCm: 160,
    depthCm: 90,
    heightCm: 75,
    colorHex: '#78350F',
    colorName: 'Walnut Solid',
    unitPrice: 5900000,
  },
  {
    templateId: 'tpl-wardrobe-2d',
    productId: 'prod-wardrobe-2d',
    variantId: 'var-wardrobe-oak',
    name: 'Lemari Pakaian 2 Pintu Sliding',
    furnitureType: 'WARDROBE',
    widthCm: 120,
    depthCm: 60,
    heightCm: 200,
    colorHex: '#B45309',
    colorName: 'Warm Oak',
    unitPrice: 3750000,
  },
];

const EPSILON_CM = 0.01;

const round1 = (value: number): number => Math.round(value * 10) / 10;
const round2 = (value: number): number => Math.round(value * 100) / 100;

export function resolveBundleDiscountPercent(itemCount: number): number {
  if (itemCount >= 4) return 12;
  if (itemCount === 3) return 8;
  if (itemCount === 2) return 5;
  return 0;
}

export function calculateSetBundlePricing(items: StagedFurnitureItem[]): BundlePricingSummary {
  const itemCount = items.length;
  const subtotal = items.reduce((sum, item) => sum + (item.unitPrice || 0), 0);
  const bundleDiscountPercent = resolveBundleDiscountPercent(itemCount);
  const discountAmount = Math.round((subtotal * bundleDiscountPercent) / 100);
  return {
    itemCount,
    subtotal,
    bundleDiscountPercent,
    discountAmount,
    bundleTotal: subtotal - discountAmount,
  };
}

export function getItemBoundingBox(item: StagedFurnitureItem): ItemBoundingBox {
  const radians = (item.rotationDeg * Math.PI) / 180;
  const absCos = Math.abs(Math.cos(radians));
  const absSin = Math.abs(Math.sin(radians));
  const effectiveWidthCm = item.widthCm * absCos + item.depthCm * absSin;
  const effectiveDepthCm = item.widthCm * absSin + item.depthCm * absCos;

  return {
    minX: item.xCm - effectiveWidthCm / 2,
    maxX: item.xCm + effectiveWidthCm / 2,
    minZ: item.zCm - effectiveDepthCm / 2,
    maxZ: item.zCm + effectiveDepthCm / 2,
    effectiveWidthCm,
    effectiveDepthCm,
  };
}

export function evaluateRoomStaging(
  roomWidthCm: number,
  roomDepthCm: number,
  items: StagedFurnitureItem[],
  minWalkwayCm = 30
): RoomStagingValidationResponse {
  const safeRoomW = Math.max(100, roomWidthCm);
  const safeRoomD = Math.max(100, roomDepthCm);
  const boxes = items.map(getItemBoundingBox);
  const boundaryViolations: BoundaryViolation[] = [];
  let occupiedAreaCm2 = 0;

  items.forEach((item, idx) => {
    const box = boxes[idx];
    occupiedAreaCm2 += Math.max(0, item.widthCm) * Math.max(0, item.depthCm);

    const overflowLeftCm = Math.max(0, -box.minX);
    const overflowRightCm = Math.max(0, box.maxX - safeRoomW);
    const overflowTopCm = Math.max(0, -box.minZ);
    const overflowBottomCm = Math.max(0, box.maxZ - safeRoomD);

    if (
      overflowLeftCm > EPSILON_CM ||
      overflowRightCm > EPSILON_CM ||
      overflowTopCm > EPSILON_CM ||
      overflowBottomCm > EPSILON_CM
    ) {
      boundaryViolations.push({
        instanceId: item.instanceId,
        itemName: item.name,
        overflowLeftCm: round1(overflowLeftCm),
        overflowRightCm: round1(overflowRightCm),
        overflowTopCm: round1(overflowTopCm),
        overflowBottomCm: round1(overflowBottomCm),
      });
    }
  });

  const collisions: CollisionPair[] = [];
  let hasTightClearance = false;

  for (let i = 0; i < items.length; i++) {
    for (let j = i + 1; j < items.length; j++) {
      const a = items[i];
      const b = items[j];
      const boxA = boxes[i];
      const boxB = boxes[j];

      const overlapW = Math.min(boxA.maxX, boxB.maxX) - Math.max(boxA.minX, boxB.minX);
      const overlapD = Math.min(boxA.maxZ, boxB.maxZ) - Math.max(boxA.minZ, boxB.minZ);

      if (overlapW > EPSILON_CM && overlapD > EPSILON_CM) {
        collisions.push({
          itemAInstanceId: a.instanceId,
          itemAName: a.name,
          itemBInstanceId: b.instanceId,
          itemBName: b.name,
          overlapWidthCm: round1(overlapW),
          overlapDepthCm: round1(overlapD),
          overlapAreaCm2: round1(overlapW * overlapD),
          severity: 'COLLISION',
        });
      } else if (minWalkwayCm > 0) {
        const gapX = Math.max(0, Math.max(boxA.minX - boxB.maxX, boxB.minX - boxA.maxX));
        const gapZ = Math.max(0, Math.max(boxA.minZ - boxB.maxZ, boxB.minZ - boxA.maxZ));
        const edgeDistance = Math.hypot(gapX, gapZ);
        if (edgeDistance < minWalkwayCm - EPSILON_CM) {
          hasTightClearance = true;
        }
      }
    }
  }

  const roomAreaCm2 = safeRoomW * safeRoomD;
  const roomAreaM2 = round2(roomAreaCm2 / 10000);
  const occupiedAreaM2 = round2(occupiedAreaCm2 / 10000);
  const floorCoveragePercent = roomAreaCm2 > 0 ? round1((occupiedAreaCm2 / roomAreaCm2) * 100) : 0;

  const hasCollisions = collisions.length > 0;
  const hasBoundaryViolations = boundaryViolations.length > 0;
  const valid = !hasCollisions && !hasBoundaryViolations;

  let status: RoomStagingValidationResponse['status'] = 'OPTIMAL';
  if (hasCollisions) {
    status = 'COLLISION';
  } else if (hasBoundaryViolations) {
    status = 'OUT_OF_BOUNDS';
  } else if (hasTightClearance || floorCoveragePercent > 65) {
    status = 'TIGHT';
  }

  return {
    valid,
    status,
    roomAreaM2,
    occupiedAreaM2,
    floorCoveragePercent,
    collisions,
    boundaryViolations,
    bundlePricing: calculateSetBundlePricing(items),
  };
}

/**
 * Automatically arranges items in clean non-overlapping rows inside the room bounds
 * with at least `gapCm` walkway clearance between furniture footprints.
 */
export function autoArrangeRoomItems(
  items: StagedFurnitureItem[],
  roomWidthCm: number,
  roomDepthCm: number,
  gapCm = 40
): StagedFurnitureItem[] {
  const safeRoomW = Math.max(100, roomWidthCm);
  const safeRoomD = Math.max(100, roomDepthCm);
  const margin = 20;

  let cursorX = margin;
  let cursorZ = margin;
  let rowMaxDepth = 0;

  return items.map((item) => {
    const box = getItemBoundingBox(item);
    const w = box.effectiveWidthCm;
    const d = box.effectiveDepthCm;

    if (cursorX + w + margin > safeRoomW && cursorX > margin) {
      cursorX = margin;
      cursorZ += rowMaxDepth + gapCm;
      rowMaxDepth = 0;
    }

    const placedX = Math.min(Math.max(w / 2 + margin, cursorX + w / 2), Math.max(w / 2, safeRoomW - w / 2));
    const placedZ = Math.min(Math.max(d / 2 + margin, cursorZ + d / 2), Math.max(d / 2, safeRoomD - d / 2));

    cursorX += w + gapCm;
    rowMaxDepth = Math.max(rowMaxDepth, d);

    return {
      ...item,
      xCm: Math.round(placedX),
      zCm: Math.round(placedZ),
    };
  });
}

function buildPreset(
  presetCode: string,
  name: string,
  description: string,
  roomType: string,
  recommendedRoomWidthCm: number,
  recommendedRoomDepthCm: number,
  items: StagedFurnitureItem[]
): RoomSetPreset {
  const pricing = calculateSetBundlePricing(items);
  return {
    presetCode,
    name,
    description,
    roomType,
    recommendedRoomWidthCm,
    recommendedRoomDepthCm,
    bundleDiscountPercent: pricing.bundleDiscountPercent,
    totalNormalPrice: pricing.subtotal,
    bundlePrice: pricing.bundleTotal,
    items,
  };
}

export const DEFAULT_ROOM_SET_PRESETS: RoomSetPreset[] = [
  buildPreset(
    'LIVING_SCANDI_SET',
    'Paket Ruang Tamu Skandinavia (3 Item)',
    'Set lengkap Sofa 3-Seater + Coffee Table Oak + Credenza TV 180cm dengan tata letak ergonomis.',
    'LIVING_ROOM',
    400,
    360,
    [
      {
        instanceId: 'scandi-sofa-1',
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
      },
      {
        instanceId: 'scandi-table-1',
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
      },
      {
        instanceId: 'scandi-credenza-1',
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
      },
    ]
  ),
  buildPreset(
    'LIVING_COMPACT_SET',
    'Paket Ruang Tamu Kompak (2 Item)',
    'Ideal untuk apartemen atau ruang keluarga 3.2m × 2.8m dengan jarak sirkulasi lega.',
    'LIVING_ROOM',
    320,
    280,
    [
      {
        instanceId: 'compact-sofa-1',
        productId: 'prod-sofa-3s',
        variantId: 'var-sofa-3s-cream',
        name: 'Sofa 3-Seater Skandinavia',
        furnitureType: 'SOFA',
        widthCm: 210,
        depthCm: 90,
        heightCm: 85,
        xCm: 160,
        zCm: 75,
        rotationDeg: 0,
        colorHex: '#D6D3D1',
        colorName: 'Cream Boucle',
        unitPrice: 4850000,
      },
      {
        instanceId: 'compact-table-1',
        productId: 'prod-coffee-table',
        variantId: 'var-coffee-oak',
        name: 'Meja Tamu Coffee Table Oak',
        furnitureType: 'COFFEE_TABLE',
        widthCm: 120,
        depthCm: 60,
        heightCm: 42,
        xCm: 160,
        zCm: 195,
        rotationDeg: 0,
        colorHex: '#B45309',
        colorName: 'Warm Oak',
        unitPrice: 1450000,
      },
    ]
  ),
  buildPreset(
    'DINING_FAMILY_SET',
    'Paket Ruang Makan Keluarga (2 Item)',
    'Meja makan 6 kursi dipadukan bufet credenza penyimpanan peralatan makan.',
    'DINING_ROOM',
    360,
    350,
    [
      {
        instanceId: 'dining-table-1',
        productId: 'prod-dining-6s',
        variantId: 'var-dining-walnut',
        name: 'Set Meja Makan 6 Kursi Marmer',
        furnitureType: 'DINING_SET',
        widthCm: 160,
        depthCm: 90,
        heightCm: 75,
        xCm: 170,
        zCm: 145,
        rotationDeg: 0,
        colorHex: '#78350F',
        colorName: 'Walnut Solid',
        unitPrice: 5900000,
      },
      {
        instanceId: 'dining-credenza-1',
        productId: 'prod-credenza-tv',
        variantId: 'var-credenza-walnut',
        name: 'Credenza Bufet Ruang Makan 180cm',
        furnitureType: 'CREDENZA',
        widthCm: 180,
        depthCm: 45,
        heightCm: 65,
        xCm: 170,
        zCm: 295,
        rotationDeg: 0,
        colorHex: '#78350F',
        colorName: 'Walnut Solid',
        unitPrice: 2650000,
      },
    ]
  ),
];
