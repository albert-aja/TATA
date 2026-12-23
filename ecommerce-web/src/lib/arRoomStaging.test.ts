import { describe, it, expect } from 'vitest';
import {
  autoArrangeRoomItems,
  calculateSetBundlePricing,
  DEFAULT_ROOM_SET_PRESETS,
  evaluateRoomStaging,
} from './arRoomStaging';
import type { StagedFurnitureItem } from '../types';

describe('arRoomStaging geometry & bundling engine', () => {
  it('validates all default room set presets as optimal and collision-free', () => {
    for (const preset of DEFAULT_ROOM_SET_PRESETS) {
      const report = evaluateRoomStaging(
        preset.recommendedRoomWidthCm,
        preset.recommendedRoomDepthCm,
        preset.items
      );
      expect(report.valid).toBe(true);
      expect(report.status).toBe('OPTIMAL');
      expect(report.collisions).toHaveLength(0);
      expect(report.boundaryViolations).toHaveLength(0);
    }
  });

  it('detects collision overlap between 3-seater sofa and coffee table', () => {
    const sofa: StagedFurnitureItem = {
      instanceId: 'sofa-1',
      productId: 'p-1',
      variantId: 'v-1',
      name: 'Sofa 3-Seater',
      furnitureType: 'SOFA',
      widthCm: 210,
      depthCm: 90,
      heightCm: 85,
      xCm: 200,
      zCm: 100,
      rotationDeg: 0,
      colorHex: '#374151',
      colorName: 'Charcoal',
      unitPrice: 4850000,
    };
    const table: StagedFurnitureItem = {
      instanceId: 'table-1',
      productId: 'p-2',
      variantId: 'v-2',
      name: 'Coffee Table',
      furnitureType: 'COFFEE_TABLE',
      widthCm: 120,
      depthCm: 60,
      heightCm: 42,
      xCm: 200,
      zCm: 145,
      rotationDeg: 0,
      colorHex: '#B45309',
      colorName: 'Oak',
      unitPrice: 1450000,
    };

    const report = evaluateRoomStaging(400, 360, [sofa, table]);
    expect(report.valid).toBe(false);
    expect(report.status).toBe('COLLISION');
    expect(report.collisions).toHaveLength(1);
    expect(report.collisions[0].overlapWidthCm).toBe(120);
    expect(report.collisions[0].overlapDepthCm).toBe(30);
    expect(report.collisions[0].overlapAreaCm2).toBe(3600);
  });

  it('autoArrangeRoomItems resolves overlapping items cleanly inside room bounds', () => {
    const stacked = DEFAULT_ROOM_SET_PRESETS[0].items.map((it) => ({
      ...it,
      xCm: 150,
      zCm: 150,
    }));

    const before = evaluateRoomStaging(420, 380, stacked);
    expect(before.status).toBe('COLLISION');
    expect(before.collisions.length).toBeGreaterThan(0);

    const arranged = autoArrangeRoomItems(stacked, 420, 380, 40);
    const after = evaluateRoomStaging(420, 380, arranged);
    expect(after.valid).toBe(true);
    expect(after.collisions).toHaveLength(0);
    expect(after.boundaryViolations).toHaveLength(0);
  });

  it('calculates tiered living room set bundle discounts (5% / 8% / 12%)', () => {
    const items = DEFAULT_ROOM_SET_PRESETS[0].items;
    expect(calculateSetBundlePricing(items.slice(0, 1)).bundleDiscountPercent).toBe(0);
    expect(calculateSetBundlePricing(items.slice(0, 2)).bundleDiscountPercent).toBe(5);
    const threePricing = calculateSetBundlePricing(items);
    expect(threePricing.bundleDiscountPercent).toBe(8);
    expect(threePricing.bundleTotal).toBeLessThan(threePricing.subtotal);
    const fourPricing = calculateSetBundlePricing([...items, { ...items[0], instanceId: 'extra-1' }]);
    expect(fourPricing.bundleDiscountPercent).toBe(12);
  });
});
