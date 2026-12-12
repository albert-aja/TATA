import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pms_mobile/core/network/models.dart';

import 'helpers.dart';

void main() {
  const sampleNotifs = [
    NotificationItem(
      id: 'n1',
      factoryId: 'fa',
      type: 'LOW_STOCK',
      title: 'Low stock: RM-01',
      body: 'Below reorder point',
      createdAt: '2026-12-12T10:00:00Z',
    ),
    NotificationItem(
      id: 'n2',
      factoryId: 'fa',
      type: 'WO_ON_HOLD',
      title: 'Work order on hold: WO-1',
      body: 'Maintenance hold',
      readAt: '2026-12-12T10:05:00Z',
      createdAt: '2026-12-12T09:50:00Z',
    ),
  ];

  testWidgets('Home hides notification bell without NOTIF_VIEW', (tester) async {
    await pumpApp(tester, api: FakeApi(), signedInAs: staff);
    expect(find.byTooltip('Notifications'), findsNothing);
  });

  testWidgets('NotificationsScreen lists notifications, filters unread, and marks read', (tester) async {
    final api = FakeApi(notificationRows: sampleNotifs);
    await pumpApp(tester, api: api, signedInAs: notifViewer);

    await tester.tap(find.byTooltip('Notifications'));
    await tester.pumpAndSettle();

    expect(find.text('Low stock: RM-01'), findsOneWidget);
    expect(find.text('Work order on hold: WO-1'), findsOneWidget);

    await tester.tap(find.byType(Switch));
    await tester.pumpAndSettle();
    expect(find.text('Low stock: RM-01'), findsOneWidget);
    expect(find.text('Work order on hold: WO-1'), findsNothing);

    await tester.tap(find.text('Mark read'));
    await tester.pumpAndSettle();
    expect(find.text('No notifications'), findsOneWidget);
  });
}
