import 'package:flutter_test/flutter_test.dart';
import 'package:pms_mobile/core/network/models.dart';
import 'package:pms_mobile/features/stock_lookup/lookup_service.dart';

import 'helpers.dart';

void main() {
  test('empty input is NotFound and makes no request', () async {
    final api = FakeApi();
    expect(await resolveCode(api, '   '), isA<NotFound>());
    expect(api.calls, 0);
  });

  test('serial match wins over lot and item', () async {
    final api = FakeApi(
      serialRows: [const SerialRow(id: 's', itemId: 'i1', itemCode: 'RM-001', serialNo: 'SN1', status: 'IN_STOCK')],
      itemRows: [widgetItem],
      stockRows: [widgetStock],
    );
    final r = await resolveCode(api, 'sn1') as Found;
    expect(r.title, 'Serial SN1');
    expect(r.stock, hasLength(1));
  });

  test('item code match returns stock', () async {
    final api = FakeApi(itemRows: [widgetItem], stockRows: [widgetStock]);
    final r = await resolveCode(api, 'rm-001') as Found;
    expect(r.item!.code, 'RM-001');
  });

  testWidgets('unknown code shows Not found', (tester) async {
    await pumpApp(tester, api: FakeApi(), signedInAs: staff);
    await tester.tap(find.text('Scan / stock lookup'));
    await tester.pumpAndSettle();
    await lookup(tester, 'ZZZ');
    expect(find.text('Not found'), findsOneWidget);
  });

  testWidgets('empty input asks for a code and sends nothing', (tester) async {
    final api = FakeApi();
    await pumpApp(tester, api: api, signedInAs: staff);
    await tester.tap(find.text('Scan / stock lookup'));
    await tester.pumpAndSettle();
    await lookup(tester, '  ');
    expect(find.text('Enter or scan a code'), findsOneWidget);
    expect(api.calls, 0);
  });
}
