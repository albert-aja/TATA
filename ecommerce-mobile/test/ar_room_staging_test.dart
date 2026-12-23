import 'package:ecommerce_mobile/models/ar_room_staging_model.dart';
import 'package:ecommerce_mobile/screens/ar_room_staging_screen.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

Widget createStagingTestApp(Widget child) {
  return ProviderScope(
    child: MaterialApp(
      locale: const Locale('id'),
      supportedLocales: const [Locale('id'), Locale('en')],
      localizationsDelegates: GlobalMaterialLocalizations.delegates,
      home: child,
    ),
  );
}

void main() {
  test('Default room set presets are collision-free and optimal', () {
    for (final preset in ArRoomStagingEngine.defaultPresets) {
      final report = ArRoomStagingEngine.evaluate(
        preset.recommendedRoomWidthCm,
        preset.recommendedRoomDepthCm,
        preset.items,
      );
      expect(report.valid, isTrue);
      expect(report.status, equals('OPTIMAL'));
      expect(report.collisions, isEmpty);
      expect(report.boundaryViolations, isEmpty);
    }
  });

  test('Engine detects exact collision overlap between sofa and coffee table', () {
    final sofa = ArRoomStagingEngine.catalogTemplates[0].copyWith(
      instanceId: 's-1',
      xCm: 200,
      zCm: 100,
    );
    final table = ArRoomStagingEngine.catalogTemplates[1].copyWith(
      instanceId: 't-1',
      xCm: 200,
      zCm: 145,
    );

    final report = ArRoomStagingEngine.evaluate(400, 360, [sofa, table]);
    expect(report.valid, isFalse);
    expect(report.status, equals('COLLISION'));
    expect(report.collisions.length, equals(1));
    expect(report.collisions.first.overlapWidthCm, equals(120.0));
    expect(report.collisions.first.overlapDepthCm, equals(30.0));
  });

  test('Auto-arrange resolves stacked collisions and tiered bundle discount applies', () {
    final stacked = ArRoomStagingEngine.defaultPresets.first.items
        .map((e) => e.copyWith(xCm: 150, zCm: 150))
        .toList();

    final before = ArRoomStagingEngine.evaluate(420, 380, stacked);
    expect(before.status, equals('COLLISION'));

    final arranged = ArRoomStagingEngine.autoArrange(stacked, 420, 380);
    final after = ArRoomStagingEngine.evaluate(420, 380, arranged);
    expect(after.valid, isTrue);
    expect(after.collisions, isEmpty);
    expect(after.bundlePricing.bundleDiscountPercent, equals(8));
  });

  testWidgets('ArRoomStagingScreen renders 3-item preset and switches modes',
      (tester) async {
    await tester.pumpWidget(createStagingTestApp(const ArRoomStagingScreen()));
    await tester.pumpAndSettle();

    expect(find.text('Studio AR Multi-Item'), findsOneWidget);
    expect(find.text('Tata Letak Optimal & Aman'), findsOneWidget);
    expect(find.textContaining('Hemat 8%'), findsOneWidget);

    await tester.tap(find.text('Kamera AR'));
    await tester.pumpAndSettle();
    expect(find.text('Proyeksi AR Multi-Item Aktif'), findsOneWidget);
  });

  testWidgets('Moving item into overlap shows collision warning and Auto-Arrange fixes it',
      (tester) async {
    await tester.pumpWidget(createStagingTestApp(const ArRoomStagingScreen()));
    await tester.pumpAndSettle();

    // Tap Geser +Z four times (+120cm) to push sofa (z=75 -> 195) onto coffee table (z=195)
    for (var i = 0; i < 4; i++) {
      await tester.tap(find.text('Geser +Z'));
      await tester.pumpAndSettle();
    }

    expect(find.text('Terdeteksi Tabrakan Furnitur'), findsOneWidget);
    expect(find.text('Atur Otomatis'), findsOneWidget);

    await tester.tap(find.text('Atur Otomatis'));
    await tester.pumpAndSettle();

    expect(find.text('Tata Letak Optimal & Aman'), findsOneWidget);
  });
}
