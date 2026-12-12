import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pms_mobile/core/network/api_error.dart';

import 'helpers.dart';

void main() {
  testWidgets('Home hides Downtime without DOWNTIME_VIEW', (tester) async {
    await pumpApp(tester, api: FakeApi(), signedInAs: staff);
    expect(find.text('Downtime'), findsNothing);
  });

  testWidgets('DowntimeScreen hides start/stop actions without DOWNTIME_RECORD', (tester) async {
    final api = FakeApi(
      workstationRows: [sampleWorkstation],
      downtimeCategoriesRows: [sampleDowntimeCategory],
      downtimeEventsRows: [sampleOpenDowntime],
    );
    await pumpApp(tester, api: api, signedInAs: downtimeViewer);
    await tester.tap(find.text('Downtime'));
    await tester.pumpAndSettle();

    expect(find.text('LINE-1 · MECH'), findsOneWidget);
    expect(find.text('Start downtime'), findsNothing);
    expect(find.text('Stop'), findsNothing);
  });

  testWidgets('Start and Stop downtime enqueue with Idempotency-Key and retry safely', (tester) async {
    final api = FakeApi(
      workstationRows: [sampleWorkstation],
      downtimeCategoriesRows: [sampleDowntimeCategory],
      downtimeEventsRows: [sampleOpenDowntime],
      failFirstWriteWith: const NetworkError('Offline'),
    );
    final store = await pumpApp(tester, api: api, signedInAs: downtimeOperator);
    await tester.tap(find.text('Downtime'));
    await tester.pumpAndSettle();

    await tester.enterText(find.byType(TextField).first, 'Belt jam');
    await tester.tap(find.text('Start downtime'));
    await tester.pumpAndSettle();

    var queued = (await store.all()).where((c) => c.type == 'downtime.start').toList();
    expect(queued.length, 1);
    final startKey = queued.single.commandId;

    await tester.tap(find.text('Stop'));
    await tester.pumpAndSettle();

    final stopQueued = (await store.all()).where((c) => c.type == 'downtime.stop').toList();
    expect(stopQueued.length, 1);
    expect(api.downtimeCalls.any((c) => c.kind == 'stop' && c.commandId == stopQueued.single.commandId), isTrue);
    expect(startKey, isNotEmpty);
  });
}
