import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';

import 'helpers.dart';

Future<void> openLookupResult(WidgetTester tester) async {
  await tester.tap(find.text('Scan / stock lookup'));
  await tester.pumpAndSettle();
  await lookup(tester, 'RM-001');
}

FakeApi apiWithItem() => FakeApi(itemRows: [widgetItem], stockRows: [widgetStock]);

void main() {
  testWidgets('user without INV_ADJUST sees no adjust action', (tester) async {
    await pumpApp(tester, api: apiWithItem(), signedInAs: staff);
    await openLookupResult(tester);
    expect(find.text('12.5 KG · RAW'), findsOneWidget);
    expect(find.text('Adjust stock'), findsNothing);
  });

  testWidgets('qty 0 or empty is rejected and nothing is queued', (tester) async {
    final store = await pumpApp(tester, api: apiWithItem(), signedInAs: adjuster);
    await openLookupResult(tester);
    await tester.tap(find.text('Adjust stock'));
    await tester.pumpAndSettle();

    await tester.tap(find.text('Save draft'));
    await tester.pumpAndSettle();
    expect(find.text('Quantity must be a number other than 0'), findsOneWidget);

    await tester.enterText(find.byType(TextField).at(0), '0');
    await tester.tap(find.text('Save draft'));
    await tester.pumpAndSettle();
    expect(find.text('Quantity must be a number other than 0'), findsOneWidget);
    expect(await store.all(), isEmpty);
  });

  testWidgets('valid draft is queued once, sent with its command_id, shown in queue', (tester) async {
    final api = apiWithItem();
    final store = await pumpApp(tester, api: api, signedInAs: adjuster);
    await openLookupResult(tester);
    await tester.tap(find.text('Adjust stock'));
    await tester.pumpAndSettle();

    await tester.enterText(find.byType(TextField).at(0), '-2,5');
    await tester.enterText(find.byType(TextField).at(1), 'Damaged');
    await tester.tap(find.text('Save draft'));
    await tester.pumpAndSettle();

    final queued = await store.all();
    expect(queued, hasLength(1));
    expect(queued.single.type, 'adjustment.create');
    expect(queued.single.payload['lines'][0]['qtyDelta'], -2.5);
    expect(queued.single.payload['warehouseId'], 'w1');
    expect(find.text('adjustment.create'), findsOneWidget);
    expect(api.adjustmentCommandIds, [queued.single.commandId]);
  });
}
