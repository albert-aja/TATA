import 'package:dio/dio.dart';

import 'api_error.dart';
import 'models.dart';

typedef TokenProvider = Future<String?> Function();

/// Thin client for pms-backend. Every failure is thrown as [ApiError].
class PmsApi {
  PmsApi(this._dio);

  /// Build a client with Bearer token injection.
  factory PmsApi.create({required String baseUrl, required TokenProvider token, HttpClientAdapter? adapter}) {
    final dio = Dio(BaseOptions(
      baseUrl: baseUrl,
      connectTimeout: const Duration(seconds: 10),
      receiveTimeout: const Duration(seconds: 20),
    ));
    if (adapter != null) dio.httpClientAdapter = adapter;
    dio.interceptors.add(InterceptorsWrapper(onRequest: (o, h) async {
      final t = await token();
      if (t != null) o.headers['Authorization'] = 'Bearer $t';
      h.next(o);
    }));
    return PmsApi(dio);
  }

  final Dio _dio;

  Future<T> _run<T>(Future<T> Function() call) async {
    try {
      return await call();
    } on DioException catch (e) {
      throw ApiError.from(e);
    }
  }

  Future<List<Map<String, dynamic>>> _list(String path, [Map<String, dynamic>? query]) => _run(() async {
        final r = await _dio.get<List<dynamic>>(path, queryParameters: _clean(query));
        return (r.data ?? const []).cast<Map<String, dynamic>>();
      });

  static Map<String, dynamic>? _clean(Map<String, dynamic>? q) {
    if (q == null) return null;
    final copy = Map.of(q)..removeWhere((_, v) => v == null);
    return copy.isEmpty ? null : copy;
  }

  Future<Me> me() => _run(() async {
        final r = await _dio.get<Map<String, dynamic>>('/api/v1/me');
        return Me.fromJson(r.data!);
      });

  Future<List<StockRow>> stock({String? warehouseId, String? itemId, String? lotId, String? binId}) async =>
      (await _list('/api/v1/stock', {'warehouseId': warehouseId, 'itemId': itemId, 'lotId': lotId, 'binId': binId}))
          .map(StockRow.fromJson)
          .toList();

  Future<List<LotRow>> lots({String? itemId}) async =>
      (await _list('/api/v1/lots', {'itemId': itemId})).map(LotRow.fromJson).toList();

  Future<List<SerialRow>> serials({String? serialNo}) async =>
      (await _list('/api/v1/serials', {'serialNo': serialNo})).map(SerialRow.fromJson).toList();

  Future<List<ItemRow>> items({String? query}) async =>
      (await _list('/api/v1/items', {'q': query})).map(ItemRow.fromJson).toList();

  /// Creates a DRAFT adjustment (does not change stock until approved on the server).
  Future<void> createAdjustmentDraft(Map<String, dynamic> body, {required String commandId}) => _run(() async {
        await _dio.post<void>(
          '/api/v1/adjustments',
          data: {...body, 'commandId': commandId},
          options: Options(headers: {'Idempotency-Key': commandId}),
        );
      });

  // ---------------------------------------------------------------- work orders (Phase 3d)
  Future<List<WorkOrderSummary>> workOrders({String? q, String? status}) async =>
      (await _list('/api/v1/work-orders', {'q': q, 'status': status}))
          .map(WorkOrderSummary.fromJson)
          .toList();

  Future<WorkOrderDetail> workOrder(String id) => _run(() async {
        final r = await _dio.get<Map<String, dynamic>>('/api/v1/work-orders/$id');
        return WorkOrderDetail.fromJson(r.data!);
      });

  Future<Genealogy> workOrderGenealogy(String id) => _run(() async {
        final r = await _dio.get<Map<String, dynamic>>('/api/v1/work-orders/$id/genealogy');
        return Genealogy.fromJson(r.data!);
      });

  Future<List<WoDefect>> workOrderDefects(String id) async =>
      (await _list('/api/v1/work-orders/$id/defects')).map(WoDefect.fromJson).toList();

  Future<List<TraceEntry>> trace({String? lotId, String? lotNo, String? serialNo, String? palletCode}) async =>
      (await _list('/api/v1/work-orders/trace', {
        'lotId': lotId,
        'lotNo': lotNo,
        'serialNo': serialNo,
        'palletCode': palletCode,
      }))
          .map(TraceEntry.fromJson)
          .toList();

  Future<void> startWorkOrder(String woId, {required String commandId}) => _run(() async {
        await _dio.post<void>(
          '/api/v1/work-orders/$woId/start',
          options: Options(headers: {'Idempotency-Key': commandId}),
        );
      });

  Future<void> completeWorkOrder(String woId, {required String commandId}) => _run(() async {
        await _dio.post<void>(
          '/api/v1/work-orders/$woId/complete',
          options: Options(headers: {'Idempotency-Key': commandId}),
        );
      });

  Future<void> consumeWorkOrder(String woId, Map<String, dynamic> body, {required String commandId}) => _run(() async {
        await _dio.post<void>(
          '/api/v1/work-orders/$woId/consumptions',
          data: body,
          options: Options(headers: {'Idempotency-Key': commandId}),
        );
      });

  Future<void> scrapWorkOrder(String woId, Map<String, dynamic> body, {required String commandId}) => _run(() async {
        await _dio.post<void>(
          '/api/v1/work-orders/$woId/scraps',
          data: body,
          options: Options(headers: {'Idempotency-Key': commandId}),
        );
      });

  Future<void> outputWorkOrder(String woId, Map<String, dynamic> body, {required String commandId}) => _run(() async {
        await _dio.post<void>(
          '/api/v1/work-orders/$woId/outputs',
          data: body,
          options: Options(headers: {'Idempotency-Key': commandId}),
        );
      });

  Future<void> recordDefect(String woId, Map<String, dynamic> body, {required String commandId}) => _run(() async {
        await _dio.post<void>(
          '/api/v1/work-orders/$woId/defects',
          data: body,
          options: Options(headers: {'Idempotency-Key': commandId}),
        );
      });

  Future<List<WorkstationRow>> workstations({String? factoryId, bool? active}) => _run(() async {
        final fid = (factoryId != null && factoryId.isNotEmpty) ? factoryId : null;
        final r = await _dio.get<List<dynamic>>(
          '/api/v1/workstations',
          queryParameters: {
            'factoryId': ?fid,
            'active': ?active,
          },
        );
        return (r.data ?? []).map((e) => WorkstationRow.fromJson(e as Map<String, dynamic>)).toList();
      });

  Future<List<DowntimeCategory>> downtimeCategories({bool? active}) => _run(() async {
        final r = await _dio.get<List<dynamic>>(
          '/api/v1/downtime-categories',
          queryParameters: {
            'active': ?active,
          },
        );
        return (r.data ?? []).map((e) => DowntimeCategory.fromJson(e as Map<String, dynamic>)).toList();
      });

  Future<List<DowntimeEvent>> downtimeEvents({String? workstationId, bool? openOnly}) => _run(() async {
        final wsId = (workstationId != null && workstationId.isNotEmpty) ? workstationId : null;
        final r = await _dio.get<List<dynamic>>(
          '/api/v1/downtime-events',
          queryParameters: {
            'workstationId': ?wsId,
            'openOnly': ?openOnly,
          },
        );
        return (r.data ?? []).map((e) => DowntimeEvent.fromJson(e as Map<String, dynamic>)).toList();
      });

  Future<void> startDowntime(Map<String, dynamic> body, {required String commandId}) => _run(() async {
        await _dio.post<void>(
          '/api/v1/downtime-events/start',
          data: body,
          options: Options(headers: {'Idempotency-Key': commandId}),
        );
      });

  Future<void> stopDowntime(String eventId, Map<String, dynamic> body, {required String commandId}) => _run(() async {
        await _dio.post<void>(
          '/api/v1/downtime-events/$eventId/stop',
          data: body,
          options: Options(headers: {'Idempotency-Key': commandId}),
        );
      });

  Future<StationView> stationView(String workstationId) => _run(() async {
        final r = await _dio.get<Map<String, dynamic>>('/api/v1/workstations/$workstationId/station');
        return StationView.fromJson(r.data!);
      });

  Future<List<NotificationItem>> notifications({bool? unreadOnly}) => _run(() async {
        final r = await _dio.get<List<dynamic>>(
          '/api/v1/notifications',
          queryParameters: {
            'unreadOnly': ?unreadOnly,
          },
        );
        return (r.data ?? []).map((e) => NotificationItem.fromJson(e as Map<String, dynamic>)).toList();
      });

  Future<int> unreadNotificationCount() => _run(() async {
        final r = await _dio.get<Map<String, dynamic>>('/api/v1/notifications/unread-count');
        return (r.data?['count'] as num?)?.toInt() ?? 0;
      });

  Future<void> markNotificationRead(String id) => _run(() async {
        await _dio.post<void>('/api/v1/notifications/$id/read');
      });

  Future<void> markAllNotificationsRead() => _run(() async {
        await _dio.post<void>('/api/v1/notifications/read-all');
      });

  Future<List<QcDefectCode>> qcDefectCodes({bool active = true}) => _run(() async {
        final r = await _dio.get<List<dynamic>>(
          '/api/v1/qc/defect-codes',
          queryParameters: {'active': active},
        );
        return (r.data ?? []).map((e) => QcDefectCode.fromJson(e as Map<String, dynamic>)).toList();
      });

  Future<List<QcInspectionSummary>> qcInspections({
    String? status,
    String? type,
    String? lotId,
  }) =>
      _run(() async {
        final r = await _dio.get<List<dynamic>>(
          '/api/v1/qc/inspections',
          queryParameters: {
            'status': ?status,
            'type': ?type,
            'lotId': ?lotId,
          },
        );
        return (r.data ?? []).map((e) => QcInspectionSummary.fromJson(e as Map<String, dynamic>)).toList();
      });

  Future<QcInspectionDetail> qcInspection(String id) => _run(() async {
        final r = await _dio.get<Map<String, dynamic>>('/api/v1/qc/inspections/$id');
        return QcInspectionDetail.fromJson(r.data!);
      });

  Future<QcInspectionDetail> upsertQcResults(
    String id,
    List<Map<String, dynamic>> results, {
    String? commandId,
  }) =>
      _run(() async {
        final r = await _dio.put<Map<String, dynamic>>(
          '/api/v1/qc/inspections/$id/results',
          data: {'results': results},
          options: commandId == null ? null : Options(headers: {'Idempotency-Key': commandId}),
        );
        return QcInspectionDetail.fromJson(r.data!);
      });

  Future<QcDefectRow> addQcDefect(
    String id,
    Map<String, dynamic> body, {
    required String commandId,
  }) =>
      _run(() async {
        final r = await _dio.post<Map<String, dynamic>>(
          '/api/v1/qc/inspections/$id/defects',
          data: body,
          options: Options(headers: {'Idempotency-Key': commandId}),
        );
        return QcDefectRow.fromJson(r.data!);
      });

  Future<QcInspectionDetail> completeQcInspection(
    String id,
    Map<String, dynamic> body, {
    required String commandId,
  }) =>
      _run(() async {
        final r = await _dio.post<Map<String, dynamic>>(
          '/api/v1/qc/inspections/$id/complete',
          data: body,
          options: Options(headers: {'Idempotency-Key': commandId}),
        );
        return QcInspectionDetail.fromJson(r.data!);
      });

  Future<QcAttachmentRow> uploadQcAttachment(
    String id, {
    required List<int> bytes,
    required String fileName,
    required String contentType,
    String? ownerType,
    String? ownerId,
    String? commandId,
  }) =>
      _run(() async {
        final form = FormData.fromMap({
          'file': MultipartFile.fromBytes(
            bytes,
            filename: fileName,
            contentType: DioMediaType.parse(contentType),
          ),
        });
        final r = await _dio.post<Map<String, dynamic>>(
          '/api/v1/qc/inspections/$id/attachments',
          data: form,
          queryParameters: {
            'ownerType': ?ownerType,
            'ownerId': ?ownerId,
          },
          options: commandId == null ? null : Options(headers: {'Idempotency-Key': commandId}),
        );
        return QcAttachmentRow.fromJson(r.data!);
      });

  Future<PoReceivingView> poForReceiving(String poId) => _run(() async {
        final r = await _dio.get<Map<String, dynamic>>('/api/v1/goods-receipts/po-lines', queryParameters: {'poId': poId});
        return PoReceivingView.fromJson(r.data!);
      });

  Future<List<GoodsReceiptSummary>> goodsReceipts({String? status}) => _run(() async {
        final r = await _dio.get<List<dynamic>>('/api/v1/goods-receipts', queryParameters: {'status': ?status});
        return (r.data ?? []).map((e) => GoodsReceiptSummary.fromJson(e as Map<String, dynamic>)).toList();
      });

  Future<GoodsReceiptSummary> createGoodsReceipt(Map<String, dynamic> body, {required String commandId}) => _run(() async {
        final r = await _dio.post<Map<String, dynamic>>(
          '/api/v1/goods-receipts',
          data: body,
          options: Options(headers: {'Idempotency-Key': commandId}),
        );
        return GoodsReceiptSummary.fromJson(r.data!);
      });

  Future<void> postGoodsReceipt(String id, {required String commandId}) => _run(() async {
        await _dio.post<void>(
          '/api/v1/goods-receipts/$id/post',
          options: Options(headers: {'Idempotency-Key': commandId}),
        );
      });

  Future<List<PutawayTaskRow>> putawayTasks({String? status}) => _run(() async {
        final r = await _dio.get<List<dynamic>>('/api/v1/putaway-tasks', queryParameters: {'status': ?status});
        return (r.data ?? []).map((e) => PutawayTaskRow.fromJson(e as Map<String, dynamic>)).toList();
      });

  Future<PutawayTaskRow> createPutawayTask(Map<String, dynamic> body, {required String commandId}) => _run(() async {
        final r = await _dio.post<Map<String, dynamic>>(
          '/api/v1/putaway-tasks',
          data: body,
          options: Options(headers: {'Idempotency-Key': commandId}),
        );
        return PutawayTaskRow.fromJson(r.data!);
      });

  Future<void> completePutawayTask(String id, {required String commandId}) => _run(() async {
        await _dio.post<void>(
          '/api/v1/putaway-tasks/$id/complete',
          options: Options(headers: {'Idempotency-Key': commandId}),
        );
      });

  Future<List<PalletRow>> pallets({String? code}) => _run(() async {
        final r = await _dio.get<List<dynamic>>('/api/v1/pallets', queryParameters: {'code': ?code});
        return (r.data ?? []).map((e) => PalletRow.fromJson(e as Map<String, dynamic>)).toList();
      });

  Future<PalletLabelPayload> printPalletLabel(String palletId, {int copies = 1, String? format, String? commandId}) => _run(() async {
        final r = await _dio.post<Map<String, dynamic>>(
          '/api/v1/pallets/$palletId/labels',
          data: {'copies': copies, 'format': ?format},
          options: commandId == null ? null : Options(headers: {'Idempotency-Key': commandId}),
        );
        return PalletLabelPayload.fromJson(r.data!);
      });

  Future<List<TransferSummaryRow>> transfers({String? status}) => _run(() async {
        final r = await _dio.get<List<dynamic>>('/api/v1/transfers', queryParameters: {'status': ?status});
        return (r.data ?? []).map((e) => TransferSummaryRow.fromJson(e as Map<String, dynamic>)).toList();
      });

  Future<TransferSummaryRow> createTransfer(Map<String, dynamic> body, {required String commandId}) => _run(() async {
        final r = await _dio.post<Map<String, dynamic>>(
          '/api/v1/transfers',
          data: body,
          options: Options(headers: {'Idempotency-Key': commandId}),
        );
        return TransferSummaryRow.fromJson(r.data!);
      });

  Future<void> postTransfer(String id, {required String commandId}) => _run(() async {
        await _dio.post<void>(
          '/api/v1/transfers/$id/post',
          options: Options(headers: {'Idempotency-Key': commandId}),
        );
      });

  Future<List<StockCountSummaryRow>> stockCounts({String? status}) => _run(() async {
        final r = await _dio.get<List<dynamic>>('/api/v1/stock-counts', queryParameters: {'status': ?status});
        return (r.data ?? []).map((e) => StockCountSummaryRow.fromJson(e as Map<String, dynamic>)).toList();
      });

  Future<StockCountDetailRow> stockCountDetail(String id) => _run(() async {
        final r = await _dio.get<Map<String, dynamic>>('/api/v1/stock-counts/$id');
        return StockCountDetailRow.fromJson(r.data!);
      });

  Future<StockCountDetailRow> recordStockCountLines(
    String id,
    List<Map<String, dynamic>> lines, {
    required String commandId,
  }) =>
      _run(() async {
        final r = await _dio.put<Map<String, dynamic>>(
          '/api/v1/stock-counts/$id/lines',
          data: {'lines': lines},
          options: Options(headers: {'Idempotency-Key': commandId}),
        );
        return StockCountDetailRow.fromJson(r.data!);
      });

  Future<void> submitStockCount(String id) => _run(() async {
        await _dio.post<void>('/api/v1/stock-counts/$id/submit');
      });

  Future<List<ApprovalInboxItem>> approvalInbox({String? docType}) => _run(() async {
        final r = await _dio.get<List<dynamic>>(
          '/api/v1/approvals/inbox',
          queryParameters: {'docType': ?docType},
        );
        return (r.data ?? []).map((e) => ApprovalInboxItem.fromJson(e as Map<String, dynamic>)).toList();
      });

  Future<ApprovalRequestDetail> approvalDetail(String id) => _run(() async {
        final r = await _dio.get<Map<String, dynamic>>('/api/v1/approvals/$id');
        return ApprovalRequestDetail.fromJson(r.data!);
      });

  Future<ApprovalRequestDetail> approveRequest(
    String id, {
    String? note,
    required String commandId,
  }) =>
      _run(() async {
        final r = await _dio.post<Map<String, dynamic>>(
          '/api/v1/approvals/$id/approve',
          data: {'note': ?note, 'via': 'MOBILE'},
          options: Options(headers: {'Idempotency-Key': commandId}),
        );
        return ApprovalRequestDetail.fromJson(r.data!);
      });

  Future<ApprovalRequestDetail> rejectRequest(
    String id, {
    required String reason,
    required String commandId,
  }) =>
      _run(() async {
        final r = await _dio.post<Map<String, dynamic>>(
          '/api/v1/approvals/$id/reject',
          data: {'reason': reason, 'via': 'MOBILE'},
          options: Options(headers: {'Idempotency-Key': commandId}),
        );
        return ApprovalRequestDetail.fromJson(r.data!);
      });
}
