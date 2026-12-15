import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../core/network/api_client.dart';
import '../../auth/providers/auth_provider.dart';

class InboundShipmentSummaryItem {
  final String id;
  final String externalShipmentNo;
  final String? factoryRef;
  final String shipToCode;
  final String status;
  final String discrepancyFlag;
  final String transferType;
  final bool intercompanyAcknowledged;
  final int lineCount;
  final int unmappedLineCount;

  const InboundShipmentSummaryItem({
    required this.id,
    required this.externalShipmentNo,
    this.factoryRef,
    required this.shipToCode,
    required this.status,
    required this.discrepancyFlag,
    required this.transferType,
    required this.intercompanyAcknowledged,
    required this.lineCount,
    required this.unmappedLineCount,
  });

  factory InboundShipmentSummaryItem.fromJson(Map<String, dynamic> json) {
    return InboundShipmentSummaryItem(
      id: json['id'].toString(),
      externalShipmentNo: json['externalShipmentNo']?.toString() ?? '',
      factoryRef: json['factoryRef']?.toString(),
      shipToCode: json['shipToCode']?.toString() ?? '',
      status: json['status']?.toString() ?? 'EXPECTED',
      discrepancyFlag: json['discrepancyFlag']?.toString() ?? 'NONE',
      transferType: json['transferType']?.toString() ?? 'INTERNAL_SAME_ENTITY',
      intercompanyAcknowledged: json['intercompanyAcknowledged'] == true,
      lineCount: (json['lineCount'] as num?)?.toInt() ?? 0,
      unmappedLineCount: (json['unmappedLineCount'] as num?)?.toInt() ?? 0,
    );
  }
}

class InboundShipmentLineItem {
  final String id;
  final int lineNo;
  final String pmsItemCode;
  final String? variantSku;
  final String? variantName;
  final String? lotNo;
  final String? palletCode;
  final int qtyExpected;
  final int qtyReceived;
  final int qtyRejected;
  final bool serialRequired;
  final String status;
  final List<String> expectedSerials;

  const InboundShipmentLineItem({
    required this.id,
    required this.lineNo,
    required this.pmsItemCode,
    this.variantSku,
    this.variantName,
    this.lotNo,
    this.palletCode,
    required this.qtyExpected,
    required this.qtyReceived,
    required this.qtyRejected,
    required this.serialRequired,
    required this.status,
    required this.expectedSerials,
  });

  int get remainingQty =>
      (qtyExpected - qtyReceived - qtyRejected).clamp(0, qtyExpected);

  factory InboundShipmentLineItem.fromJson(Map<String, dynamic> json) {
    return InboundShipmentLineItem(
      id: json['id'].toString(),
      lineNo: (json['lineNo'] as num?)?.toInt() ?? 1,
      pmsItemCode: json['pmsItemCode']?.toString() ?? '',
      variantSku: json['variantSku']?.toString(),
      variantName: json['variantName']?.toString(),
      lotNo: json['lotNo']?.toString(),
      palletCode: json['palletCode']?.toString(),
      qtyExpected: (json['qtyExpected'] as num?)?.toInt() ?? 0,
      qtyReceived: (json['qtyReceived'] as num?)?.toInt() ?? 0,
      qtyRejected: (json['qtyRejected'] as num?)?.toInt() ?? 0,
      serialRequired: json['serialRequired'] == true,
      status: json['status']?.toString() ?? 'PENDING_MAPPING',
      expectedSerials: (json['expectedSerials'] as List<dynamic>? ?? const [])
          .map((e) => e.toString())
          .toList(),
    );
  }
}

class InboundShipmentDetailData {
  final InboundShipmentSummaryItem summary;
  final List<InboundShipmentLineItem> lines;

  const InboundShipmentDetailData({required this.summary, required this.lines});

  factory InboundShipmentDetailData.fromJson(Map<String, dynamic> json) {
    return InboundShipmentDetailData(
      summary: InboundShipmentSummaryItem.fromJson(
        json['summary'] as Map<String, dynamic>,
      ),
      lines: (json['lines'] as List<dynamic>? ?? const [])
          .cast<Map<String, dynamic>>()
          .map(InboundShipmentLineItem.fromJson)
          .toList(),
    );
  }
}

class IssuedPurchaseOrderItem {
  final String id;
  final String poNumber;
  final String supplierName;
  final List<Map<String, dynamic>> items;

  const IssuedPurchaseOrderItem({
    required this.id,
    required this.poNumber,
    required this.supplierName,
    required this.items,
  });

  factory IssuedPurchaseOrderItem.fromJson(Map<String, dynamic> json) {
    return IssuedPurchaseOrderItem(
      id: json['id'].toString(),
      poNumber: json['poNumber']?.toString() ?? json['id'].toString(),
      supplierName: json['supplierName']?.toString() ?? '-',
      items: (json['items'] as List<dynamic>? ?? const [])
          .cast<Map<String, dynamic>>(),
    );
  }
}

class InboundReceivingService {
  final ApiClient _client;

  InboundReceivingService(this._client);

  Future<List<InboundShipmentSummaryItem>> fetchInboundShipments(
    String storeId,
  ) async {
    final res = await _client.dio.get(
      '/api/v1/pms-integration/inbound-shipments',
      queryParameters: {'storeId': storeId},
    );
    return (res.data as List<dynamic>? ?? const [])
        .cast<Map<String, dynamic>>()
        .map(InboundShipmentSummaryItem.fromJson)
        .toList();
  }

  Future<InboundShipmentDetailData> fetchInboundShipmentDetail(
    String id,
  ) async {
    final res = await _client.dio.get(
      '/api/v1/pms-integration/inbound-shipments/$id',
    );
    return InboundShipmentDetailData.fromJson(
      res.data as Map<String, dynamic>,
    );
  }

  Future<void> receiveInboundShipment(
    String id, {
    required bool intercompanyAcknowledged,
    required List<Map<String, dynamic>> lines,
    String? notes,
  }) async {
    await _client.dio.post(
      '/api/v1/pms-integration/inbound-shipments/$id/receive',
      data: {
        'intercompanyAcknowledged': intercompanyAcknowledged,
        'notes': notes,
        'lines': lines,
      },
    );
  }

  Future<List<IssuedPurchaseOrderItem>> fetchIssuedPurchaseOrders(
    String storeId,
  ) async {
    final res = await _client.dio.get(
      '/api/purchase-orders',
      queryParameters: {'storeId': storeId, 'status': 'ISSUED'},
    );
    return (res.data as List<dynamic>? ?? const [])
        .cast<Map<String, dynamic>>()
        .map(IssuedPurchaseOrderItem.fromJson)
        .toList();
  }

  Future<void> receiveAndFinalizePurchaseOrder(
    IssuedPurchaseOrderItem po,
  ) async {
    final created = await _client.dio.post(
      '/api/purchase-receipts',
      data: {'purchaseOrderId': po.id, 'notes': 'Received via Worker App'},
    );
    final receiptId = (created.data as Map<String, dynamic>)['id'].toString();
    final items = po.items.isNotEmpty
        ? po.items
        : ((await _client.dio.get('/api/purchase-orders/${po.id}/items')).data
                  as List<dynamic>? ??
              const [])
            .cast<Map<String, dynamic>>();

    for (final item in items) {
      final qty = (item['quantity'] as num?)?.toInt() ?? 0;
      if (qty <= 0) continue;
      await _client.dio.put(
        '/api/purchase-receipts/$receiptId/items',
        data: {
          'purchaseOrderItemId': item['id'].toString(),
          'acceptedQuantity': qty,
          'rejectedQuantity': 0,
        },
      );
    }
    await _client.dio.post('/api/purchase-receipts/$receiptId/finalize');
  }
}

final inboundReceivingServiceProvider = Provider<InboundReceivingService>((ref) {
  return InboundReceivingService(ref.read(apiClientProvider));
});
