import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:sms_mobile/core/models/user_profile.dart';
import 'package:sms_mobile/core/network/api_client.dart';
import 'package:sms_mobile/features/auth/providers/auth_provider.dart';
import 'package:sms_mobile/features/inventory/screens/inbound_receipt_screen.dart';
import 'package:sms_mobile/features/inventory/services/inbound_receiving_service.dart';
import 'package:sms_mobile/l10n/app_localizations.dart';

class _FakeAuthNotifier extends AuthNotifier {
  @override
  AuthState build() => const AuthState(
        user: UserProfile(
          id: 'emp-1',
          fullName: 'Budi Gudang',
          employeeNumber: 'EMP-01',
          storeId: 'store-01',
          storeName: 'Jakarta Flagship',
          roles: ['MANAGER'],
          permissions: ['INBOUND_RECEIPT_MANAGE', 'INVENTORY_MANAGE'],
        ),
      );
}

class _FakeInboundReceivingService extends InboundReceivingService {
  _FakeInboundReceivingService() : super(ApiClient());

  bool shipmentReceived = false;
  bool receivedIntercompanyAck = false;
  bool poFinalized = false;

  @override
  Future<List<InboundShipmentSummaryItem>> fetchInboundShipments(
    String storeId,
  ) async {
    return const [
      InboundShipmentSummaryItem(
        id: 'inb-1',
        externalShipmentNo: 'SHP/FAC-1/2026/001',
        factoryRef: 'FAC-1',
        shipToCode: 'JKT-01',
        status: 'EXPECTED',
        discrepancyFlag: 'NONE',
        transferType: 'INTERCOMPANY',
        intercompanyAcknowledged: false,
        lineCount: 1,
        unmappedLineCount: 0,
      ),
    ];
  }

  @override
  Future<InboundShipmentDetailData> fetchInboundShipmentDetail(
    String id,
  ) async {
    return const InboundShipmentDetailData(
      summary: InboundShipmentSummaryItem(
        id: 'inb-1',
        externalShipmentNo: 'SHP/FAC-1/2026/001',
        factoryRef: 'FAC-1',
        shipToCode: 'JKT-01',
        status: 'EXPECTED',
        discrepancyFlag: 'NONE',
        transferType: 'INTERCOMPANY',
        intercompanyAcknowledged: false,
        lineCount: 1,
        unmappedLineCount: 0,
      ),
      lines: [
        InboundShipmentLineItem(
          id: 'line-1',
          lineNo: 1,
          pmsItemCode: 'FG-TV-55',
          variantSku: 'TV-55-4K',
          variantName: 'Smart TV 55',
          lotNo: 'LOT-202612-001',
          palletCode: 'PLT-001',
          qtyExpected: 2,
          qtyReceived: 0,
          qtyRejected: 0,
          serialRequired: false,
          status: 'MAPPED',
          expectedSerials: [],
        ),
      ],
    );
  }

  @override
  Future<void> receiveInboundShipment(
    String id, {
    required bool intercompanyAcknowledged,
    required List<Map<String, dynamic>> lines,
    String? notes,
  }) async {
    shipmentReceived = true;
    receivedIntercompanyAck = intercompanyAcknowledged;
  }

  @override
  Future<List<IssuedPurchaseOrderItem>> fetchIssuedPurchaseOrders(
    String storeId,
  ) async {
    return const [
      IssuedPurchaseOrderItem(
        id: 'po-1',
        poNumber: 'PO-202612-0001',
        supplierName: 'PT Elektronik Nusantara',
        items: [
          {'id': 'poi-1', 'quantity': 3},
        ],
      ),
    ];
  }

  @override
  Future<void> receiveAndFinalizePurchaseOrder(
    IssuedPurchaseOrderItem po,
  ) async {
    poFinalized = true;
  }
}

void main() {
  testWidgets(
    'InboundReceiptScreen receives factory shipment with intercompany ack and finalizes supplier PO',
    (tester) async {
      final fakeSvc = _FakeInboundReceivingService();
      await tester.pumpWidget(
        ProviderScope(
          overrides: [
            authProvider.overrideWith(_FakeAuthNotifier.new),
            inboundReceivingServiceProvider.overrideWithValue(fakeSvc),
          ],
          child: const MaterialApp(
            locale: Locale('en'),
            supportedLocales: AppLocalizations.supportedLocales,
            localizationsDelegates: AppLocalizations.localizationsDelegates,
            home: InboundReceiptScreen(),
          ),
        ),
      );
      await tester.pumpAndSettle();

      // Tab 1: Factory Shipments
      expect(find.text('SHP/FAC-1/2026/001'), findsOneWidget);
      await tester.tap(find.text('SHP/FAC-1/2026/001'));
      await tester.pumpAndSettle();

      expect(find.textContaining('FG-TV-55'), findsOneWidget);
      await tester.tap(find.byType(Checkbox));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Confirm Receipt'));
      await tester.pumpAndSettle();

      expect(fakeSvc.shipmentReceived, isTrue);
      expect(fakeSvc.receivedIntercompanyAck, isTrue);

      // Tab 2: Supplier POs
      await tester.tap(find.textContaining('Supplier POs'));
      await tester.pumpAndSettle();
      expect(find.text('PO-202612-0001'), findsOneWidget);
      await tester.tap(find.text('Receive & Finalize PO'));
      await tester.pumpAndSettle();

      expect(fakeSvc.poFinalized, isTrue);
    },
  );
}
