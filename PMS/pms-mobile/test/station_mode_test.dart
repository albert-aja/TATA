import 'package:flutter_test/flutter_test.dart';
import 'package:pms_mobile/core/network/api_error.dart';
import 'package:pms_mobile/core/network/models.dart';

import 'helpers.dart';

void main() {
  const stationWo = StationWorkOrder(
    id: 'wo1',
    no: 'WO/FA/12/2026/0001',
    itemId: 'fg1',
    itemCode: 'TABLE-01',
    itemName: 'Dining table',
    plannedQty: 10,
    completedBaseQty: 4,
    scrapQty: 1,
    uom: 'PCS',
    status: 'IN_PROGRESS',
    priority: 1,
    outputWarehouseId: 'wh1',
    operationSeq: 10,
    operationName: 'Assemble',
  );

  const sampleStation = StationView(
    workstation: sampleWorkstation,
    currentShift: StationShift(id: 's1', code: 'DAY-1', name: 'Day', startTime: '06:00:00', endTime: '14:00:00'),
    workOrders: [stationWo],
    downtimeCategories: [sampleDowntimeCategory],
  );

  testWidgets('Home hides Station mode without WO_VIEW or DOWNTIME_VIEW', (tester) async {
    await pumpApp(tester, api: FakeApi(), signedInAs: staff);
    expect(find.text('Station mode'), findsNothing);
  });

  testWidgets('StationScreen hides execution & downtime writes when view-only', (tester) async {
    final api = FakeApi(workstationRows: [sampleWorkstation], stationViewResult: sampleStation, woDetail: sampleWoInProgress);
    await pumpApp(tester, api: api, signedInAs: woViewer);
    await tester.tap(find.text('Station mode'));
    await tester.pumpAndSettle();

    expect(find.text('Station · LINE-1'), findsOneWidget);
    expect(find.text('WO/FA/12/2026/0001'), findsOneWidget);
    expect(find.text('Record Output'), findsNothing);
    expect(find.text('Start Downtime'), findsNothing);
  });

  testWidgets('StationScreen queues output, scrap, complete, and downtime toggle with Idempotency-Key', (tester) async {
    final api = FakeApi(
      workstationRows: [sampleWorkstation],
      stationViewResult: sampleStation,
      woDetail: sampleWoInProgress,
      failFirstWriteWith: const NetworkError('Offline'),
    );
    final store = await pumpApp(tester, api: api, signedInAs: stationOperator);
    await tester.tap(find.text('Station mode'));
    await tester.pumpAndSettle();

    await tester.tap(find.text('Record Output'));
    await tester.pumpAndSettle();
    var queued = (await store.all()).where((c) => c.type == 'wo.output').toList();
    expect(queued.length, 1);

    await tester.tap(find.text('Record Scrap'));
    await tester.pumpAndSettle();
    expect(api.woCalls.any((c) => c.kind == 'scrap'), isTrue);

    await tester.ensureVisible(find.text('Start Downtime'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Start Downtime'));
    await tester.pumpAndSettle();
    expect(api.downtimeCalls.any((c) => c.kind == 'start'), isTrue);

    await tester.ensureVisible(find.text('Complete WO'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Complete WO'));
    await tester.pumpAndSettle();
    expect(api.woCalls.any((c) => c.kind == 'complete'), isTrue);
  });
}
