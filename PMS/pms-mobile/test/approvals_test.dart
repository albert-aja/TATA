import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:pms_mobile/core/network/api_error.dart';
import 'package:pms_mobile/core/network/models.dart';
import 'package:pms_mobile/core/offline/command.dart';

import 'helpers.dart';

void main() {
  const approver = Me(
    fullName: 'Dewi Approver',
    permissions: {'APPROVAL_VIEW', 'INV_ADJUST_APPROVE'},
  );

  const sampleInbox = [
    ApprovalInboxItem(
      id: 'req-1',
      docType: 'ADJUSTMENT',
      docId: 'adj-1',
      docNo: 'ADJ/FAC1/001',
      requestedBy: 'u-req',
      requestedAt: '2026-12-15T10:00:00Z',
      status: 'PENDING',
      currentStepNo: 1,
      activeStepName: 'Warehouse Approval',
      activeStepMode: 'SEQUENTIAL',
      approvalsSoFar: 0,
      minApprovals: 1,
      metrics: {'qty_abs': 25},
    ),
  ];

  testWidgets('approvals inbox displays pending request and approves with offline queue fallback', (tester) async {
    final api = FakeApi(
      meResult: approver,
      approvalInboxRows: sampleInbox,
      failFirstWriteWith: const NetworkError('offline'),
    );
    final store = await pumpApp(tester, api: api, signedInAs: approver);

    await tester.tap(find.text('Approvals'));
    await tester.pumpAndSettle();

    expect(find.text('ADJUSTMENT · ADJ/FAC1/001'), findsOneWidget);
    await tester.tap(find.text('Approve'));
    await tester.pumpAndSettle();

    await tester.enterText(find.byType(TextField).last, 'OK checked');
    await tester.tap(find.text('Approve').last);
    await tester.pumpAndSettle();

    final queued = await store.all();
    expect(queued, hasLength(1));
    expect(queued.single.type, 'approval.approve');
    expect(queued.single.status, CommandStatus.pending);

    await store.resetSending();
    await tester.tap(find.byTooltip('Refresh'));
    await tester.pumpAndSettle();
  });

  testWidgets('reject requires non-blank reason and sends MOBILE decision', (tester) async {
    final api = FakeApi(
      meResult: approver,
      approvalInboxRows: sampleInbox,
    );
    final store = await pumpApp(tester, api: api, signedInAs: approver);

    await tester.tap(find.text('Approvals'));
    await tester.pumpAndSettle();

    await tester.tap(find.text('Reject'));
    await tester.pumpAndSettle();

    // Button disabled while blank
    await tester.tap(find.text('Reject').last);
    await tester.pumpAndSettle();
    expect(api.approvalCalls, isEmpty);

    await tester.enterText(find.byType(TextField).last, 'Wrong count');
    await tester.pumpAndSettle();
    await tester.tap(find.text('Reject').last);
    await tester.pumpAndSettle();

    expect(api.approvalCalls.where((c) => c.kind == 'approval.reject'), hasLength(1));
    expect((await store.all()).single.status, CommandStatus.done);
  });
}
