import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pms_mobile/core/network/api_error.dart';
import 'package:pms_mobile/core/network/models.dart';
import 'package:pms_mobile/core/offline/command.dart';

import 'helpers.dart';

void main() {
  const whOperator = Me(
    fullName: 'Budi Warehouse',
    permissions: {'INV_VIEW', 'INV_RECEIVE', 'INV_PUTAWAY', 'INV_PALLET', 'INV_TRANSFER', 'INV_COUNT'},
  );

  testWidgets('receive goods loads PO lines and queues idempotent draft', (tester) async {
    final api = FakeApi(
      meResult: whOperator,
      poReceivingView: const PoReceivingView(
        id: 'po-1',
        no: 'PO/FAC1/001',
        factoryId: 'f1',
        supplierId: 'sup-1',
        supplierCode: 'SUP-01',
        status: 'APPROVED',
        lines: [
          PoReceivingLine(
            id: 'pol-1',
            lineNo: 1,
            itemId: 'item-1',
            itemCode: 'RM-STL',
            itemName: 'Steel Coil',
            uom: 'KG',
            qty: 100,
            openBase: 100,
            baseUom: 'KG',
          ),
        ],
      ),
    );
    final store = await pumpApp(tester, api: api, signedInAs: whOperator);

    await tester.tap(find.text('Receive goods'));
    await tester.pumpAndSettle();

    await tester.enterText(find.byType(TextField).first, 'po-1');
    await tester.tap(find.text('Load PO lines'));
    await tester.pumpAndSettle();

    expect(find.text('PO PO/FAC1/001 · SUP-01'), findsOneWidget);
    await tester.enterText(find.widgetWithText(TextField, 'Receiving Warehouse ID'), 'w1');
    await tester.tap(find.text('Receive'));
    await tester.pumpAndSettle();

    expect(api.warehouseCalls.where((c) => c.kind == 'receipt.create'), hasLength(1));
    expect((await store.all()).single.status, CommandStatus.done);
  });

  testWidgets('putaway screen completes task and prints SSCC pallet label', (tester) async {
    final api = FakeApi(
      meResult: whOperator,
      putawayTaskRows: const [
        PutawayTaskRow(
          id: 'put-1',
          no: 'PUT/FAC1/001',
          warehouseId: 'w1',
          palletId: 'pal-1',
          palletCode: '000123456789000001',
          toBinId: 'bin-b',
          status: 'OPEN',
        ),
      ],
      palletRows: const [
        PalletRow(
          id: 'pal-1',
          code: '000123456789000001',
          warehouseId: 'w1',
          status: 'CLOSED',
          contentCount: 1,
        ),
      ],
    );
    await pumpApp(tester, api: api, signedInAs: whOperator);

    await tester.tap(find.text('Putaway & labels'));
    await tester.pumpAndSettle();

    expect(find.text('PUT/FAC1/001 · 000123456789000001'), findsOneWidget);
    await tester.tap(find.text('Complete'));
    await tester.pumpAndSettle();
    expect(api.warehouseCalls.where((c) => c.kind == 'putaway.complete'), hasLength(1));

    await tester.tap(find.text('Print label'));
    await tester.pumpAndSettle();
    expect(find.text('Label ready: (00)000123456789000001'), findsOneWidget);
  });

  testWidgets('transfer and stock count flows queue commands cleanly', (tester) async {
    final api = FakeApi(
      meResult: whOperator,
      stockCountRows: const [
        StockCountSummaryRow(
          id: 'cnt-1',
          no: 'CNT/FAC1/001',
          warehouseId: 'w1',
          countType: 'CYCLE',
          status: 'OPEN',
          lineCount: 1,
        ),
      ],
      stockCountDetailResult: const StockCountDetailRow(
        id: 'cnt-1',
        no: 'CNT/FAC1/001',
        warehouseId: 'w1',
        countType: 'CYCLE',
        status: 'OPEN',
        lines: [
          StockCountLineRow(
            lineNo: 1,
            itemId: 'i1',
            itemCode: 'RM-STL',
            inventoryClass: 'RAW',
            systemQty: 10,
            uom: 'KG',
          ),
        ],
      ),
    );
    await pumpApp(tester, api: api, signedInAs: whOperator);

    // Internal transfer
    await tester.tap(find.text('Internal transfers'));
    await tester.pumpAndSettle();
    await tester.enterText(find.widgetWithText(TextField, 'From Warehouse ID'), 'w1');
    await tester.enterText(find.widgetWithText(TextField, 'To Warehouse ID'), 'w2');
    await tester.enterText(find.widgetWithText(TextField, 'Item ID'), 'i1');
    await tester.tap(find.text('Create transfer'));
    await tester.pumpAndSettle();
    expect(api.warehouseCalls.where((c) => c.kind == 'transfer.create'), hasLength(1));

    await tester.pageBack();
    await tester.pumpAndSettle();

    // Stock count
    await tester.tap(find.text('Stock counts'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Open'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Save counts'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Submit count'));
    await tester.pumpAndSettle();
    expect(api.warehouseCalls.where((c) => c.kind == 'count.lines'), hasLength(1));
    expect(api.warehouseCalls.where((c) => c.kind == 'count.submit'), hasLength(1));
  });

  testWidgets('rejected offline command supports Edit & resend conflict recovery', (tester) async {
    final api = FakeApi(
      meResult: whOperator,
      failFirstWriteWith: const BusinessError(422, 'Reason is too vague'),
    );
    final store = await pumpApp(tester, api: api, signedInAs: whOperator);

    await store.insert(Command(
      commandId: 'cmd-1',
      type: 'adjustment.create',
      payload: {'reason': 'bad'},
    ));

    await tester.tap(find.text('Offline queue'));
    await tester.pumpAndSettle();

    expect(find.textContaining('Rejected by server'), findsOneWidget);
    expect(find.text('Edit & resend'), findsOneWidget);

    await tester.tap(find.text('Edit & resend'));
    await tester.pumpAndSettle();
    await tester.enterText(find.widgetWithText(TextField, 'Reason / note'), 'Damaged pallet corner');
    await tester.tap(find.text('Resend'));
    await tester.pumpAndSettle();

    final stored = (await store.all()).single;
    expect(stored.status, CommandStatus.done);
    expect(stored.payload['reason'], 'Damaged pallet corner');
    expect(find.textContaining('Synchronized'), findsOneWidget);
  });
}
