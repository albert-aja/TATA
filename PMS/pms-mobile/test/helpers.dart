import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pms_mobile/app/app.dart';
import 'package:pms_mobile/core/auth/auth_controller.dart';
import 'package:pms_mobile/core/auth/auth_gateway.dart';
import 'package:pms_mobile/core/media/photo_picker.dart';
import 'package:pms_mobile/core/network/models.dart';
import 'package:pms_mobile/core/network/pms_api.dart';
import 'package:pms_mobile/core/offline/command_store.dart';
import 'package:pms_mobile/core/providers.dart';

class RecordedCall {
  const RecordedCall(this.kind, this.woId, this.commandId, [this.body]);
  final String kind;
  final String woId;
  final String commandId;
  final Map<String, dynamic>? body;
}

class FakeApi implements PmsApi {
  FakeApi({
    this.meResult = const Me(fullName: 'Ani', permissions: {'INV_VIEW'}),
    this.serialRows = const [],
    this.lotRows = const [],
    this.itemRows = const [],
    this.stockRows = const [],
    this.woSummaries = const [],
    this.woDetail,
    this.genealogyResult,
    this.defectRows = const [],
    this.traceRows = const [],
    this.workstationRows = const [],
    this.downtimeCategoriesRows = const [],
    this.downtimeEventsRows = const [],
    this.stationViewResult,
    this.notificationRows = const [],
    this.qcDefectCodeRows = const [],
    this.qcInspectionRows = const [],
    this.qcInspectionDetail,
    this.failFirstWriteWith,
  });

  Me meResult;
  List<SerialRow> serialRows;
  List<LotRow> lotRows;
  List<ItemRow> itemRows;
  List<StockRow> stockRows;
  List<WorkOrderSummary> woSummaries;
  WorkOrderDetail? woDetail;
  Genealogy? genealogyResult;
  List<WoDefect> defectRows;
  List<TraceEntry> traceRows;
  List<WorkstationRow> workstationRows;
  List<DowntimeCategory> downtimeCategoriesRows;
  List<DowntimeEvent> downtimeEventsRows;
  StationView? stationViewResult;
  List<NotificationItem> notificationRows;
  List<QcDefectCode> qcDefectCodeRows;
  List<QcInspectionSummary> qcInspectionRows;
  QcInspectionDetail? qcInspectionDetail;
  Object? failFirstWriteWith;
  int calls = 0;
  final List<String> adjustmentCommandIds = [];
  final List<RecordedCall> woCalls = [];
  final List<RecordedCall> downtimeCalls = [];
  final List<RecordedCall> qcCalls = [];

  @override
  Future<Me> me() async {
    calls++;
    return meResult;
  }

  @override
  Future<List<SerialRow>> serials({String? serialNo}) async {
    calls++;
    return serialRows;
  }

  @override
  Future<List<LotRow>> lots({String? itemId}) async {
    calls++;
    return lotRows;
  }

  @override
  Future<List<ItemRow>> items({String? query}) async {
    calls++;
    return itemRows;
  }

  @override
  Future<List<StockRow>> stock({String? warehouseId, String? itemId, String? lotId, String? binId}) async {
    calls++;
    return stockRows;
  }

  @override
  Future<void> createAdjustmentDraft(Map<String, dynamic> body, {required String commandId}) async {
    adjustmentCommandIds.add(commandId);
  }

  @override
  Future<List<WorkOrderSummary>> workOrders({String? q, String? status}) async {
    calls++;
    return woSummaries.where((w) {
      if (status != null && status.isNotEmpty && w.status != status) return false;
      if (q != null && q.trim().isNotEmpty) {
        final term = q.trim().toLowerCase();
        return w.no.toLowerCase().contains(term) ||
            w.itemCode.toLowerCase().contains(term) ||
            w.itemName.toLowerCase().contains(term);
      }
      return true;
    }).toList();
  }

  @override
  Future<WorkOrderDetail> workOrder(String id) async {
    calls++;
    if (woDetail != null) return woDetail!;
    return sampleWoReleased;
  }

  @override
  Future<Genealogy> workOrderGenealogy(String id) async {
    calls++;
    return genealogyResult ?? Genealogy(workOrderId: id, workOrderNo: 'WO/FA/12/2026/0001');
  }

  @override
  Future<List<WoDefect>> workOrderDefects(String id) async {
    calls++;
    return defectRows;
  }

  @override
  Future<List<TraceEntry>> trace({String? lotId, String? lotNo, String? serialNo, String? palletCode}) async {
    calls++;
    return traceRows;
  }

  void _maybeFail() {
    if (failFirstWriteWith != null) {
      final err = failFirstWriteWith!;
      failFirstWriteWith = null;
      throw err;
    }
  }

  @override
  Future<void> startWorkOrder(String woId, {required String commandId}) async {
    _maybeFail();
    woCalls.add(RecordedCall('start', woId, commandId));
  }

  @override
  Future<void> completeWorkOrder(String woId, {required String commandId}) async {
    _maybeFail();
    woCalls.add(RecordedCall('complete', woId, commandId));
  }

  @override
  Future<void> consumeWorkOrder(String woId, Map<String, dynamic> body, {required String commandId}) async {
    _maybeFail();
    woCalls.add(RecordedCall('consume', woId, commandId, body));
  }

  @override
  Future<void> scrapWorkOrder(String woId, Map<String, dynamic> body, {required String commandId}) async {
    _maybeFail();
    woCalls.add(RecordedCall('scrap', woId, commandId, body));
  }

  @override
  Future<void> outputWorkOrder(String woId, Map<String, dynamic> body, {required String commandId}) async {
    _maybeFail();
    woCalls.add(RecordedCall('output', woId, commandId, body));
  }

  @override
  Future<void> recordDefect(String woId, Map<String, dynamic> body, {required String commandId}) async {
    _maybeFail();
    woCalls.add(RecordedCall('defect', woId, commandId, body));
  }

  @override
  Future<List<WorkstationRow>> workstations({String? factoryId, bool? active}) async {
    calls++;
    return workstationRows;
  }

  @override
  Future<List<DowntimeCategory>> downtimeCategories({bool? active}) async {
    calls++;
    return downtimeCategoriesRows;
  }

  @override
  Future<List<DowntimeEvent>> downtimeEvents({String? workstationId, bool? openOnly}) async {
    calls++;
    return downtimeEventsRows;
  }

  @override
  Future<void> startDowntime(Map<String, dynamic> body, {required String commandId}) async {
    _maybeFail();
    downtimeCalls.add(RecordedCall('start', body['workstationId'] as String? ?? '', commandId, body));
  }

  @override
  Future<void> stopDowntime(String eventId, Map<String, dynamic> body, {required String commandId}) async {
    _maybeFail();
    downtimeCalls.add(RecordedCall('stop', eventId, commandId, body));
  }

  @override
  Future<StationView> stationView(String workstationId) async {
    calls++;
    return stationViewResult!;
  }

  @override
  Future<List<NotificationItem>> notifications({bool? unreadOnly}) async {
    calls++;
    if (unreadOnly == true) {
      return notificationRows.where((n) => n.isUnread).toList();
    }
    return notificationRows;
  }

  @override
  Future<int> unreadNotificationCount() async {
    calls++;
    return notificationRows.where((n) => n.isUnread).length;
  }

  @override
  Future<void> markNotificationRead(String id) async {
    calls++;
    notificationRows = [
      for (final n in notificationRows)
        if (n.id == id)
          NotificationItem(
            id: n.id,
            factoryId: n.factoryId,
            type: n.type,
            title: n.title,
            body: n.body,
            entityType: n.entityType,
            entityId: n.entityId,
            readAt: '2026-12-12T10:10:00Z',
            createdAt: n.createdAt,
          )
        else
          n,
    ];
  }

  @override
  Future<void> markAllNotificationsRead() async {
    calls++;
    notificationRows = [
      for (final n in notificationRows)
        NotificationItem(
          id: n.id,
          factoryId: n.factoryId,
          type: n.type,
          title: n.title,
          body: n.body,
          entityType: n.entityType,
          entityId: n.entityId,
          readAt: n.readAt ?? '2026-12-12T10:10:00Z',
          createdAt: n.createdAt,
        ),
    ];
  }

  @override
  Future<List<QcDefectCode>> qcDefectCodes({bool active = true}) async {
    calls++;
    return qcDefectCodeRows.where((d) => !active || d.active).toList();
  }

  @override
  Future<List<QcInspectionSummary>> qcInspections({String? status, String? type, String? lotId}) async {
    calls++;
    return qcInspectionRows.where((i) {
      if (status != null && i.status != status) return false;
      if (type != null && i.inspectionType != type) return false;
      if (lotId != null && i.lotId != lotId) return false;
      return true;
    }).toList();
  }

  @override
  Future<QcInspectionDetail> qcInspection(String id) async {
    calls++;
    return qcInspectionDetail!;
  }

  @override
  Future<QcInspectionDetail> upsertQcResults(
    String id,
    List<Map<String, dynamic>> results, {
    String? commandId,
  }) async {
    _maybeFail();
    qcCalls.add(RecordedCall('results', id, commandId ?? '', {'results': results}));
    final cur = qcInspectionDetail!;
    qcInspectionDetail = QcInspectionDetail(
      id: cur.id,
      no: cur.no,
      factoryId: cur.factoryId,
      planId: cur.planId,
      planCode: cur.planCode,
      planVersion: cur.planVersion,
      inspectionType: cur.inspectionType,
      subjectType: cur.subjectType,
      subjectId: cur.subjectId,
      itemId: cur.itemId,
      itemCode: cur.itemCode,
      itemName: cur.itemName,
      lotId: cur.lotId,
      lotNo: cur.lotNo,
      lotStatus: cur.lotStatus,
      lotExpiresAt: cur.lotExpiresAt,
      sampleQty: cur.sampleQty,
      uom: cur.uom,
      status: cur.status == 'PENDING' ? 'IN_PROGRESS' : cur.status,
      inspectorId: cur.inspectorId,
      startedAt: cur.startedAt,
      completedAt: cur.completedAt,
      decisionNote: cur.decisionNote,
      checklist: cur.checklist,
      defects: cur.defects,
      attachments: cur.attachments,
    );
    return qcInspectionDetail!;
  }

  @override
  Future<QcDefectRow> addQcDefect(
    String id,
    Map<String, dynamic> body, {
    required String commandId,
  }) async {
    _maybeFail();
    qcCalls.add(RecordedCall('defect', id, commandId, body));
    final code = qcDefectCodeRows.where((c) => c.id == body['defectCodeId']).firstOrNull;
    final row = QcDefectRow(
      id: 'def-${qcCalls.length}',
      defectCodeId: body['defectCodeId'] as String,
      defectCode: code?.code ?? 'DEF',
      defectName: code?.name ?? 'Defect',
      qty: (body['qty'] as num).toInt(),
      severity: (body['severity'] as String?) ?? code?.defaultSeverity ?? 'MINOR',
      note: body['note'] as String?,
      recordedAt: '2026-12-13T10:00:00Z',
    );
    final cur = qcInspectionDetail;
    if (cur != null) {
      qcInspectionDetail = QcInspectionDetail(
        id: cur.id,
        no: cur.no,
        factoryId: cur.factoryId,
        planId: cur.planId,
        planCode: cur.planCode,
        planVersion: cur.planVersion,
        inspectionType: cur.inspectionType,
        subjectType: cur.subjectType,
        subjectId: cur.subjectId,
        itemId: cur.itemId,
        itemCode: cur.itemCode,
        itemName: cur.itemName,
        lotId: cur.lotId,
        lotNo: cur.lotNo,
        lotStatus: cur.lotStatus,
        lotExpiresAt: cur.lotExpiresAt,
        sampleQty: cur.sampleQty,
        uom: cur.uom,
        status: cur.status,
        inspectorId: cur.inspectorId,
        startedAt: cur.startedAt,
        completedAt: cur.completedAt,
        decisionNote: cur.decisionNote,
        checklist: cur.checklist,
        defects: [...cur.defects, row],
        attachments: cur.attachments,
      );
    }
    return row;
  }

  @override
  Future<QcAttachmentRow> uploadQcAttachment(
    String id, {
    required List<int> bytes,
    required String fileName,
    required String contentType,
    String? ownerType,
    String? ownerId,
    String? commandId,
  }) async {
    _maybeFail();
    qcCalls.add(RecordedCall('attachment', id, commandId ?? '', {
      'fileName': fileName,
      'contentType': contentType,
      'sizeBytes': bytes.length,
      'ownerType': ?ownerType,
      'ownerId': ?ownerId,
    }));
    final row = QcAttachmentRow(
      id: 'att-${qcCalls.length}',
      ownerType: ownerType ?? 'INSPECTION',
      ownerId: ownerId ?? id,
      fileName: fileName,
      contentType: contentType,
      sizeBytes: bytes.length,
      sha256: 'deadbeef',
      capturedAt: '2026-12-13T10:05:00Z',
    );
    final cur = qcInspectionDetail;
    if (cur != null) {
      qcInspectionDetail = QcInspectionDetail(
        id: cur.id,
        no: cur.no,
        factoryId: cur.factoryId,
        planId: cur.planId,
        planCode: cur.planCode,
        planVersion: cur.planVersion,
        inspectionType: cur.inspectionType,
        subjectType: cur.subjectType,
        subjectId: cur.subjectId,
        itemId: cur.itemId,
        itemCode: cur.itemCode,
        itemName: cur.itemName,
        lotId: cur.lotId,
        lotNo: cur.lotNo,
        lotStatus: cur.lotStatus,
        lotExpiresAt: cur.lotExpiresAt,
        sampleQty: cur.sampleQty,
        uom: cur.uom,
        status: cur.status,
        inspectorId: cur.inspectorId,
        startedAt: cur.startedAt,
        completedAt: cur.completedAt,
        decisionNote: cur.decisionNote,
        checklist: cur.checklist,
        defects: cur.defects,
        attachments: [...cur.attachments, row],
      );
    }
    return row;
  }

  @override
  Future<QcInspectionDetail> completeQcInspection(
    String id,
    Map<String, dynamic> body, {
    required String commandId,
  }) async {
    _maybeFail();
    qcCalls.add(RecordedCall('complete', id, commandId, body));
    final cur = qcInspectionDetail!;
    final outcome = body['outcome'] as String;
    final nextStatus = switch (outcome) {
      'PASS' => 'PASSED',
      'FAIL' => 'FAILED',
      _ => 'CONDITIONAL',
    };
    qcInspectionDetail = QcInspectionDetail(
      id: cur.id,
      no: cur.no,
      factoryId: cur.factoryId,
      planId: cur.planId,
      planCode: cur.planCode,
      planVersion: cur.planVersion,
      inspectionType: cur.inspectionType,
      subjectType: cur.subjectType,
      subjectId: cur.subjectId,
      itemId: cur.itemId,
      itemCode: cur.itemCode,
      itemName: cur.itemName,
      lotId: cur.lotId,
      lotNo: cur.lotNo,
      lotStatus: outcome == 'FAIL' ? 'QUARANTINE' : 'AVAILABLE',
      lotExpiresAt: (body['extendExpiresAt'] as String?) ?? cur.lotExpiresAt,
      sampleQty: cur.sampleQty,
      uom: cur.uom,
      status: nextStatus,
      inspectorId: cur.inspectorId,
      startedAt: cur.startedAt,
      completedAt: '2026-12-13T10:10:00Z',
      decisionNote: body['decisionNote'] as String?,
      checklist: cur.checklist,
      defects: cur.defects,
      attachments: cur.attachments,
    );
    return qcInspectionDetail!;
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class FakeGateway implements AuthGateway {
  FakeGateway({this.signInError});
  Object? signInError;

  @override
  Future<void> signIn(String email, String password) async {
    if (signInError != null) throw signInError!;
  }

  @override
  Future<void> signOut() async {}

  @override
  Future<String?> accessToken() async => 'tok';
}

/// Auth already signed in with [me].
class PresetAuth extends AuthController {
  PresetAuth(this.me);
  final Me me;

  @override
  AuthState build() => AuthState(AuthStatus.signedIn, me: me);
}

Future<InMemoryCommandStore> pumpApp(
  WidgetTester tester, {
  required FakeApi api,
  FakeGateway? gateway,
  Me? signedInAs,
  PhotoPicker? photoPicker,
}) async {
  final store = InMemoryCommandStore();
  await tester.pumpWidget(ProviderScope(
    key: UniqueKey(),
    overrides: [
      authGatewayProvider.overrideWithValue(gateway ?? FakeGateway()),
      apiProvider.overrideWithValue(api),
      commandStoreProvider.overrideWithValue(store),
      if (photoPicker != null) photoPickerProvider.overrideWithValue(photoPicker),
      if (signedInAs != null) authControllerProvider.overrideWith(() => PresetAuth(signedInAs)),
    ],
    child: const PmsApp(watchConnectivity: false),
  ));
  await tester.pumpAndSettle();
  return store;
}

class FakePhotoPicker implements PhotoPicker {
  FakePhotoPicker(this.next);
  PickedPhoto? next;

  @override
  Future<PickedPhoto?> pickPhoto() async => next;
}

const staff = Me(fullName: 'Ani', permissions: {'INV_VIEW'});
const adjuster = Me(
  fullName: 'Budi',
  permissions: {'INV_VIEW', 'INV_ADJUST'},
  grants: [MeGrant(roleCode: 'FACTORY_MANAGER', scopeType: 'WAREHOUSE', scopeId: 'w1')],
);
const woViewer = Me(fullName: 'Vina', permissions: {'WO_VIEW'});
const woOperator = Me(fullName: 'Oka', permissions: {'WO_VIEW', 'WO_EXECUTE'});
const downtimeViewer = Me(fullName: 'Dina', permissions: {'DOWNTIME_VIEW'});
const downtimeOperator = Me(fullName: 'Doni', permissions: {'DOWNTIME_VIEW', 'DOWNTIME_RECORD'});
const stationOperator = Me(fullName: 'Sari', permissions: {'WO_VIEW', 'WO_EXECUTE', 'DOWNTIME_VIEW', 'DOWNTIME_RECORD'});
const notifViewer = Me(fullName: 'Nia', permissions: {'NOTIF_VIEW'});
const qcViewer = Me(fullName: 'Qira', permissions: {'QC_VIEW'});
const qcInspector = Me(fullName: 'Qira', permissions: {'QC_VIEW', 'QC_INSPECT'});
const qcOverrider = Me(fullName: 'Qira', permissions: {'QC_VIEW', 'QC_INSPECT', 'QC_OVERRIDE'});

const sampleWorkstation = WorkstationRow(id: 'ws1', factoryId: 'fa', code: 'LINE-1', name: 'Assembly 1', type: 'LINE');
const sampleDowntimeCategory = DowntimeCategory(id: 'dc1', code: 'MECH', name: 'Mechanical', planned: false);
const sampleOpenDowntime = DowntimeEvent(
  id: 'dt1',
  factoryId: 'fa',
  workstationId: 'ws1',
  workstationCode: 'LINE-1',
  categoryCode: 'MECH',
  reason: 'Motor trip',
  startedAt: '2026-12-12T08:00:00Z',
);

const widgetItem = ItemRow(id: 'i1', code: 'RM-001', name: 'Steel sheet', baseUom: 'KG');
const widgetStock = StockRow(
  itemId: 'i1',
  itemCode: 'RM-001',
  itemName: 'Steel sheet',
  baseUom: 'KG',
  inventoryClass: 'RAW',
  qtyOnHand: 12.5,
  qtyReserved: 2.5,
  qtyAvailable: 10,
  warehouseId: 'w1',
);

const sampleWoSummary = WorkOrderSummary(
  id: 'wo1',
  no: 'WO/FA/12/2026/0001',
  factoryId: 'fa',
  itemId: 'fg1',
  itemCode: 'TABLE-01',
  itemName: 'Dining table',
  plannedQty: 10,
  uom: 'PCS',
  status: 'RELEASED',
);

const sampleWoReleased = WorkOrderDetail(
  id: 'wo1',
  no: 'WO/FA/12/2026/0001',
  factoryId: 'fa',
  itemId: 'fg1',
  itemCode: 'TABLE-01',
  itemName: 'Dining table',
  plannedQty: 10,
  uom: 'PCS',
  plannedBaseQty: 10,
  status: 'RELEASED',
  outputWarehouseId: 'wh1',
  requirements: [
    WoRequirement(
      lineNo: 1,
      componentItemId: 'rm1',
      componentCode: 'SCREW',
      componentName: 'Screw',
      requiredQty: 20,
      uom: 'PCS',
      reservedQty: 10,
      issuedQty: 10,
    ),
  ],
  operations: [
    WoOperation(seq: 10, name: 'Assemble', workstationType: 'ASSEMBLY', workstationCode: 'ASM-1', status: 'PENDING', qcRequired: false, plannedMinutes: 30),
  ],
);

const sampleWoInProgress = WorkOrderDetail(
  id: 'wo1',
  no: 'WO/FA/12/2026/0001',
  factoryId: 'fa',
  itemId: 'fg1',
  itemCode: 'TABLE-01',
  itemName: 'Dining table',
  plannedQty: 10,
  uom: 'PCS',
  plannedBaseQty: 10,
  status: 'IN_PROGRESS',
  outputWarehouseId: 'wh1',
  completedBaseQty: 4,
  requirements: [
    WoRequirement(
      lineNo: 1,
      componentItemId: 'rm1',
      componentCode: 'SCREW',
      componentName: 'Screw',
      requiredQty: 20,
      uom: 'PCS',
      reservedQty: 0,
      issuedQty: 10,
    ),
  ],
);

const sampleGenealogy = Genealogy(
  workOrderId: 'wo1',
  workOrderNo: 'WO/FA/12/2026/0001',
  inputs: [
    GenealogyInput(componentItemId: 'rm1', componentCode: 'SCREW', lotId: 'lot1', lotNo: 'RM-LOT-1', issuedQty: 10),
  ],
  outputs: [
    GenealogyOutput(
      itemId: 'fg1',
      itemCode: 'TABLE-01',
      lotId: 'fgLot1',
      lotNo: 'FG-LOT-1',
      qty: 4,
      serials: ['TATA-FG-000001'],
      pallets: [PalletRef(palletId: 'p1', code: '000614141000000018', status: 'OPEN')],
    ),
  ],
);

Future<void> lookup(WidgetTester tester, String code) async {
  await tester.enterText(find.byType(TextField).first, code);
  await tester.tap(find.text('Search'));
  await tester.pumpAndSettle();
}
