import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pms_mobile/core/network/models.dart';

import 'helpers.dart';

void main() {
  testWidgets('empty trace input validates without calling API', (tester) async {
    final api = FakeApi();
    await pumpApp(tester, api: api, signedInAs: woViewer);
    await tester.tap(find.text('Genealogy trace'));
    await tester.pumpAndSettle();

    await tester.tap(find.text('Search'));
    await tester.pumpAndSettle();
    expect(find.text('Enter or scan a code'), findsOneWidget);
    expect(api.calls, 0);
  });

  testWidgets('trace displays matching work orders, serials and pallets, and empty state when none', (tester) async {
    final api = FakeApi(traceRows: const [
      TraceEntry(
        workOrderId: 'wo1',
        workOrderNo: 'WO/FA/12/2026/0001',
        factoryId: 'fa',
        role: 'INPUT',
        qty: 5,
        outputs: [
          GenealogyOutput(
            itemId: 'fg1',
            itemCode: 'TABLE-01',
            lotId: 'fgLot1',
            lotNo: 'FG-LOT-1',
            qty: 5,
            serials: ['TATA-FG-000001'],
            pallets: [PalletRef(palletId: 'p1', code: '000614141000000018', status: 'OPEN')],
          ),
        ],
      ),
    ]);
    await pumpApp(tester, api: api, signedInAs: woViewer);
    await tester.tap(find.text('Genealogy trace'));
    await tester.pumpAndSettle();

    await tester.enterText(find.byType(TextField).first, 'RM-LOT-1');
    await tester.tap(find.text('Search'));
    await tester.pumpAndSettle();

    expect(find.text('WO/FA/12/2026/0001'), findsOneWidget);
    expect(find.textContaining('FG-LOT-1'), findsOneWidget);
    expect(find.textContaining('TATA-FG-000001'), findsOneWidget);
    expect(find.textContaining('000614141000000018'), findsOneWidget);

    api.traceRows = const [];
    await tester.enterText(find.byType(TextField).first, 'UNKNOWN');
    await tester.tap(find.text('Search'));
    await tester.pumpAndSettle();
    expect(find.text('No trace entries found'), findsOneWidget);
  });
}
