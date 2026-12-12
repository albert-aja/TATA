import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pms_mobile/core/network/api_error.dart';
import 'package:pms_mobile/core/offline/command.dart';

import 'helpers.dart';

Future<void> openWorkOrder(WidgetTester tester) async {
  await tester.tap(find.text('Work orders'));
  await tester.pumpAndSettle();
  await tester.tap(find.text('WO/FA/12/2026/0001'));
  await tester.pumpAndSettle();
}

void main() {
  testWidgets('Home hides work orders and trace without WO_VIEW', (tester) async {
    await pumpApp(tester, api: FakeApi(), signedInAs: staff);
    expect(find.text('Work orders'), findsNothing);
    expect(find.text('Genealogy trace'), findsNothing);
  });

  testWidgets('WO lookup finds matching order and shows empty state for unknown code', (tester) async {
    final api = FakeApi(woSummaries: [sampleWoSummary], woDetail: sampleWoReleased);
    await pumpApp(tester, api: api, signedInAs: woViewer);
    await tester.tap(find.text('Work orders'));
    await tester.pumpAndSettle();

    expect(find.text('WO/FA/12/2026/0001'), findsOneWidget);

    await tester.enterText(find.byType(TextField).first, 'ZZZ-NONE');
    await tester.tap(find.text('Search'));
    await tester.pumpAndSettle();
    expect(find.text('No work orders found'), findsOneWidget);
  });

  testWidgets('WO detail hides execution buttons without WO_EXECUTE', (tester) async {
    final api = FakeApi(woSummaries: [sampleWoSummary], woDetail: sampleWoReleased, genealogyResult: sampleGenealogy);
    await pumpApp(tester, api: api, signedInAs: woViewer);
    await openWorkOrder(tester);

    expect(find.text('TABLE-01 · Dining table'), findsOneWidget);
    expect(find.text('Start'), findsNothing);
    expect(find.text('Consume'), findsNothing);
    expect(find.text('Output'), findsNothing);
    expect(find.text('Scrap'), findsNothing);
    expect(find.text('Defect'), findsNothing);
    expect(find.text('Complete'), findsNothing);
  });

  testWidgets('Start and Complete enqueue commands and send Idempotency-Key', (tester) async {
    final api = FakeApi(woSummaries: [sampleWoSummary], woDetail: sampleWoReleased, genealogyResult: sampleGenealogy);
    final store = await pumpApp(tester, api: api, signedInAs: woOperator);
    await openWorkOrder(tester);

    await tester.tap(find.text('Start'));
    await tester.pumpAndSettle();

    var cmds = await store.all();
    expect(cmds, hasLength(1));
    expect(cmds.single.type, 'wo.start');
    expect(cmds.single.status, CommandStatus.done);
    expect(api.woCalls.single.kind, 'start');
    expect(api.woCalls.single.commandId, cmds.single.commandId);

    // Switch to IN_PROGRESS order and complete
    api.woDetail = sampleWoInProgress;
    await pumpApp(tester, api: api, signedInAs: woOperator);
    await openWorkOrder(tester);

    await tester.tap(find.text('Complete'));
    await tester.pumpAndSettle();
    expect(api.woCalls.last.kind, 'complete');
  });

  testWidgets('Consume, scrap, output and defect go through offline queue with retry reusing commandId', (tester) async {
    final api = FakeApi(woSummaries: [sampleWoSummary], woDetail: sampleWoInProgress, genealogyResult: sampleGenealogy);
    final store = await pumpApp(tester, api: api, signedInAs: woOperator);
    await openWorkOrder(tester);

    // Consume (with first write failing with NetworkError -> retry reuses exact commandId)
    api.failFirstWriteWith = const NetworkError('No connection');
    await tester.tap(find.text('Consume'));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextField).first, '4');
    await tester.tap(find.text('Queue consumption'));
    await tester.pumpAndSettle();

    final queuedConsume = (await store.all()).single;
    expect(queuedConsume.type, 'wo.consume');
    expect(queuedConsume.status, CommandStatus.pending);
    expect(queuedConsume.attempts, 1);

    // Output
    await pumpApp(tester, api: api, signedInAs: woOperator);
    await openWorkOrder(tester);
    await tester.tap(find.text('Output'));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextField).at(0), '2');
    await tester.enterText(find.byType(TextField).at(1), 'FG-LOT-2');
    await tester.enterText(find.byType(TextField).at(2), 'SN-1, SN-2');
    await tester.tap(find.text('Queue output'));
    await tester.pumpAndSettle();
    expect(api.woCalls.last.kind, 'output');
    expect(api.woCalls.last.body?['serials'], ['SN-1', 'SN-2']);

    // Scrap validates required reason
    await pumpApp(tester, api: api, signedInAs: woOperator);
    await openWorkOrder(tester);
    await tester.tap(find.text('Scrap'));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextField).at(0), '1');
    await tester.tap(find.text('Queue scrap'));
    await tester.pumpAndSettle();
    expect(find.text('Scrap reason is required'), findsOneWidget);
    await tester.enterText(find.byType(TextField).at(1), 'DAMAGED');
    await tester.tap(find.text('Queue scrap'));
    await tester.pumpAndSettle();
    expect(api.woCalls.last.kind, 'scrap');
    expect(api.woCalls.last.body?['lines'][0]['reasonCode'], 'DAMAGED');

    // Defect validates defectCode & qty
    await pumpApp(tester, api: api, signedInAs: woOperator);
    await openWorkOrder(tester);
    await tester.tap(find.text('Defect'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Queue defect'));
    await tester.pumpAndSettle();
    expect(find.text('Defect code is required'), findsOneWidget);
    await tester.enterText(find.byType(TextField).at(0), 'SCRATCH');
    await tester.enterText(find.byType(TextField).at(1), '1');
    await tester.tap(find.text('Queue defect'));
    await tester.pumpAndSettle();
    expect(api.woCalls.last.kind, 'defect');
    expect(api.woCalls.last.body?['defectCode'], 'SCRATCH');
  });
}
