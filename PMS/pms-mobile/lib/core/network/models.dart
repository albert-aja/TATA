class MeGrant {
  const MeGrant({required this.roleCode, required this.scopeType, this.scopeId, this.scopeName});
  final String roleCode;
  final String scopeType;
  final String? scopeId;
  final String? scopeName;

  factory MeGrant.fromJson(Map<String, dynamic> j) => MeGrant(
        roleCode: j['roleCode'] as String,
        scopeType: j['scopeType'] as String,
        scopeId: j['scopeId'] as String?,
        scopeName: j['scopeName'] as String?,
      );
}

class Me {
  const Me({required this.fullName, required this.permissions, this.grants = const []});
  final String fullName;
  final Set<String> permissions;
  final List<MeGrant> grants;

  bool can(String permission) => permissions.contains(permission);

  factory Me.fromJson(Map<String, dynamic> j) => Me(
        fullName: j['fullName'] as String,
        permissions: ((j['permissions'] as List?) ?? const []).cast<String>().toSet(),
        grants: ((j['grants'] as List?) ?? const [])
            .map((g) => MeGrant.fromJson(g as Map<String, dynamic>))
            .toList(),
      );
}

class StockRow {
  const StockRow({
    required this.itemId,
    required this.itemCode,
    required this.itemName,
    required this.baseUom,
    required this.inventoryClass,
    required this.qtyOnHand,
    this.qtyReserved = 0,
    this.qtyAvailable,
    this.warehouseId,
    this.binId,
    this.lotNo,
  });
  final String itemId;
  final String itemCode;
  final String itemName;
  final String baseUom;
  final String inventoryClass;
  final num qtyOnHand;
  final num qtyReserved;
  final num? qtyAvailable;
  final String? warehouseId;
  final String? binId;
  final String? lotNo;

  num get effectiveAvailable => qtyAvailable ?? (qtyOnHand - qtyReserved);

  factory StockRow.fromJson(Map<String, dynamic> j) => StockRow(
        itemId: j['itemId'] as String,
        itemCode: j['itemCode'] as String,
        itemName: j['itemName'] as String,
        baseUom: j['baseUom'] as String,
        inventoryClass: j['inventoryClass'] as String,
        qtyOnHand: j['qtyOnHand'] as num,
        qtyReserved: (j['qtyReserved'] as num?) ?? 0,
        qtyAvailable: j['qtyAvailable'] as num?,
        warehouseId: j['warehouseId'] as String?,
        binId: j['binId'] as String?,
        lotNo: j['lotNo'] as String?,
      );
}

class LotRow {
  const LotRow({required this.id, required this.itemId, required this.itemCode, required this.lotNo, this.status});
  final String id;
  final String itemId;
  final String itemCode;
  final String lotNo;
  final String? status;

  factory LotRow.fromJson(Map<String, dynamic> j) => LotRow(
        id: j['id'] as String,
        itemId: j['itemId'] as String,
        itemCode: j['itemCode'] as String,
        lotNo: j['lotNo'] as String,
        status: j['status'] as String?,
      );
}

class SerialRow {
  const SerialRow({
    required this.id,
    required this.itemId,
    required this.itemCode,
    required this.serialNo,
    this.lotNo,
    this.status,
    this.warehouseId,
    this.binId,
  });
  final String id;
  final String itemId;
  final String itemCode;
  final String serialNo;
  final String? lotNo;
  final String? status;
  final String? warehouseId;
  final String? binId;

  factory SerialRow.fromJson(Map<String, dynamic> j) => SerialRow(
        id: j['id'] as String,
        itemId: j['itemId'] as String,
        itemCode: j['itemCode'] as String,
        serialNo: j['serialNo'] as String,
        lotNo: j['lotNo'] as String?,
        status: j['status'] as String?,
        warehouseId: j['warehouseId'] as String?,
        binId: j['binId'] as String?,
      );
}

class ItemRow {
  const ItemRow({required this.id, required this.code, required this.name, required this.baseUom});
  final String id;
  final String code;
  final String name;
  final String baseUom;

  factory ItemRow.fromJson(Map<String, dynamic> j) => ItemRow(
        id: j['id'] as String,
        code: j['code'] as String,
        name: j['name'] as String,
        baseUom: j['baseUom'] as String,
      );
}

class WorkOrderSummary {
  const WorkOrderSummary({
    required this.id,
    required this.no,
    required this.factoryId,
    required this.itemId,
    required this.itemCode,
    required this.itemName,
    required this.plannedQty,
    required this.uom,
    required this.status,
    this.priority = 5,
  });
  final String id;
  final String no;
  final String factoryId;
  final String itemId;
  final String itemCode;
  final String itemName;
  final num plannedQty;
  final String uom;
  final String status;
  final int priority;

  factory WorkOrderSummary.fromJson(Map<String, dynamic> j) => WorkOrderSummary(
        id: j['id'] as String,
        no: j['no'] as String,
        factoryId: j['factoryId'] as String,
        itemId: j['itemId'] as String,
        itemCode: j['itemCode'] as String,
        itemName: j['itemName'] as String,
        plannedQty: j['plannedQty'] as num,
        uom: j['uom'] as String,
        status: j['status'] as String,
        priority: (j['priority'] as int?) ?? 5,
      );
}

class WoOperation {
  const WoOperation({
    required this.seq,
    required this.name,
    required this.workstationType,
    this.workstationCode,
    required this.status,
    required this.qcRequired,
    required this.plannedMinutes,
  });
  final int seq;
  final String name;
  final String workstationType;
  final String? workstationCode;
  final String status;
  final bool qcRequired;
  final num plannedMinutes;

  factory WoOperation.fromJson(Map<String, dynamic> j) => WoOperation(
        seq: j['seq'] as int,
        name: j['name'] as String,
        workstationType: j['workstationType'] as String,
        workstationCode: j['workstationCode'] as String?,
        status: j['status'] as String,
        qcRequired: (j['qcRequired'] as bool?) ?? false,
        plannedMinutes: (j['plannedMinutes'] as num?) ?? 0,
      );
}

class WoRequirement {
  const WoRequirement({
    required this.lineNo,
    required this.componentItemId,
    required this.componentCode,
    required this.componentName,
    required this.requiredQty,
    required this.uom,
    this.reservedQty = 0,
    this.issuedQty = 0,
    this.consumedQty = 0,
    this.returnedQty = 0,
    this.scrappedQty = 0,
  });
  final int lineNo;
  final String componentItemId;
  final String componentCode;
  final String componentName;
  final num requiredQty;
  final String uom;
  final num reservedQty;
  final num issuedQty;
  final num consumedQty;
  final num returnedQty;
  final num scrappedQty;

  num get wipQty => issuedQty - returnedQty - consumedQty - scrappedQty;

  factory WoRequirement.fromJson(Map<String, dynamic> j) => WoRequirement(
        lineNo: j['lineNo'] as int,
        componentItemId: j['componentItemId'] as String,
        componentCode: j['componentCode'] as String,
        componentName: j['componentName'] as String,
        requiredQty: j['requiredQty'] as num,
        uom: j['uom'] as String,
        reservedQty: (j['reservedQty'] as num?) ?? 0,
        issuedQty: (j['issuedQty'] as num?) ?? 0,
        consumedQty: (j['consumedQty'] as num?) ?? 0,
        returnedQty: (j['returnedQty'] as num?) ?? 0,
        scrappedQty: (j['scrappedQty'] as num?) ?? 0,
      );
}

class WorkOrderDetail {
  const WorkOrderDetail({
    required this.id,
    required this.no,
    required this.factoryId,
    required this.itemId,
    required this.itemCode,
    required this.itemName,
    required this.plannedQty,
    required this.uom,
    required this.plannedBaseQty,
    required this.status,
    this.outputWarehouseId,
    this.completedBaseQty = 0,
    this.operations = const [],
    this.requirements = const [],
  });
  final String id;
  final String no;
  final String factoryId;
  final String itemId;
  final String itemCode;
  final String itemName;
  final num plannedQty;
  final String uom;
  final num plannedBaseQty;
  final String status;
  final String? outputWarehouseId;
  final num completedBaseQty;
  final List<WoOperation> operations;
  final List<WoRequirement> requirements;

  factory WorkOrderDetail.fromJson(Map<String, dynamic> j) => WorkOrderDetail(
        id: j['id'] as String,
        no: j['no'] as String,
        factoryId: j['factoryId'] as String,
        itemId: j['itemId'] as String,
        itemCode: j['itemCode'] as String,
        itemName: j['itemName'] as String,
        plannedQty: j['plannedQty'] as num,
        uom: j['uom'] as String,
        plannedBaseQty: (j['plannedBaseQty'] as num?) ?? (j['plannedQty'] as num),
        status: j['status'] as String,
        outputWarehouseId: j['outputWarehouseId'] as String?,
        completedBaseQty: (j['completedBaseQty'] as num?) ?? 0,
        operations: ((j['operations'] as List?) ?? const [])
            .map((e) => WoOperation.fromJson(e as Map<String, dynamic>))
            .toList(),
        requirements: ((j['requirements'] as List?) ?? const [])
            .map((e) => WoRequirement.fromJson(e as Map<String, dynamic>))
            .toList(),
      );
}

class PalletRef {
  const PalletRef({required this.palletId, required this.code, required this.status});
  final String palletId;
  final String code;
  final String status;

  factory PalletRef.fromJson(Map<String, dynamic> j) => PalletRef(
        palletId: j['palletId'] as String,
        code: j['code'] as String,
        status: (j['status'] as String?) ?? '',
      );
}

class GenealogyInput {
  const GenealogyInput({
    required this.componentItemId,
    required this.componentCode,
    this.lotId,
    this.lotNo,
    this.issuedQty = 0,
    this.returnedQty = 0,
    this.consumedQty = 0,
    this.scrappedQty = 0,
    this.serials = const [],
    this.pallets = const [],
  });
  final String componentItemId;
  final String componentCode;
  final String? lotId;
  final String? lotNo;
  final num issuedQty;
  final num returnedQty;
  final num consumedQty;
  final num scrappedQty;
  final List<String> serials;
  final List<PalletRef> pallets;

  num get wipQty => issuedQty - returnedQty - consumedQty - scrappedQty;

  factory GenealogyInput.fromJson(Map<String, dynamic> j) => GenealogyInput(
        componentItemId: j['componentItemId'] as String,
        componentCode: j['componentCode'] as String,
        lotId: j['lotId'] as String?,
        lotNo: j['lotNo'] as String?,
        issuedQty: (j['issuedQty'] as num?) ?? 0,
        returnedQty: (j['returnedQty'] as num?) ?? 0,
        consumedQty: (j['consumedQty'] as num?) ?? 0,
        scrappedQty: (j['scrappedQty'] as num?) ?? 0,
        serials: ((j['serials'] as List?) ?? const []).cast<String>(),
        pallets: ((j['pallets'] as List?) ?? const [])
            .map((e) => PalletRef.fromJson(e as Map<String, dynamic>))
            .toList(),
      );
}

class GenealogyOutput {
  const GenealogyOutput({
    required this.itemId,
    required this.itemCode,
    this.lotId,
    this.lotNo,
    required this.qty,
    this.serials = const [],
    this.pallets = const [],
  });
  final String itemId;
  final String itemCode;
  final String? lotId;
  final String? lotNo;
  final num qty;
  final List<String> serials;
  final List<PalletRef> pallets;

  factory GenealogyOutput.fromJson(Map<String, dynamic> j) => GenealogyOutput(
        itemId: j['itemId'] as String,
        itemCode: j['itemCode'] as String,
        lotId: j['lotId'] as String?,
        lotNo: j['lotNo'] as String?,
        qty: j['qty'] as num,
        serials: ((j['serials'] as List?) ?? const []).cast<String>(),
        pallets: ((j['pallets'] as List?) ?? const [])
            .map((e) => PalletRef.fromJson(e as Map<String, dynamic>))
            .toList(),
      );
}

class Genealogy {
  const Genealogy({
    required this.workOrderId,
    required this.workOrderNo,
    this.inputs = const [],
    this.outputs = const [],
  });
  final String workOrderId;
  final String workOrderNo;
  final List<GenealogyInput> inputs;
  final List<GenealogyOutput> outputs;

  factory Genealogy.fromJson(Map<String, dynamic> j) => Genealogy(
        workOrderId: j['workOrderId'] as String,
        workOrderNo: j['workOrderNo'] as String,
        inputs: ((j['inputs'] as List?) ?? const [])
            .map((e) => GenealogyInput.fromJson(e as Map<String, dynamic>))
            .toList(),
        outputs: ((j['outputs'] as List?) ?? const [])
            .map((e) => GenealogyOutput.fromJson(e as Map<String, dynamic>))
            .toList(),
      );
}

class TraceEntry {
  const TraceEntry({
    required this.workOrderId,
    required this.workOrderNo,
    required this.factoryId,
    required this.role,
    required this.qty,
    this.outputs = const [],
    this.inputs = const [],
  });
  final String workOrderId;
  final String workOrderNo;
  final String factoryId;
  final String role;
  final num qty;
  final List<GenealogyOutput> outputs;
  final List<GenealogyInput> inputs;

  factory TraceEntry.fromJson(Map<String, dynamic> j) => TraceEntry(
        workOrderId: j['workOrderId'] as String,
        workOrderNo: j['workOrderNo'] as String,
        factoryId: j['factoryId'] as String,
        role: j['role'] as String,
        qty: j['qty'] as num,
        outputs: ((j['outputs'] as List?) ?? const [])
            .map((e) => GenealogyOutput.fromJson(e as Map<String, dynamic>))
            .toList(),
        inputs: ((j['inputs'] as List?) ?? const [])
            .map((e) => GenealogyInput.fromJson(e as Map<String, dynamic>))
            .toList(),
      );
}

class WoDefect {
  const WoDefect({
    required this.id,
    required this.docNo,
    required this.defectCode,
    required this.severity,
    required this.qty,
    required this.uom,
    this.lotNo,
    this.note,
  });
  final String id;
  final String docNo;
  final String defectCode;
  final String severity;
  final num qty;
  final String uom;
  final String? lotNo;
  final String? note;

  factory WoDefect.fromJson(Map<String, dynamic> j) => WoDefect(
        id: j['id'] as String,
        docNo: j['docNo'] as String,
        defectCode: j['defectCode'] as String,
        severity: j['severity'] as String,
        qty: j['qty'] as num,
        uom: j['uom'] as String,
        lotNo: j['lotNo'] as String?,
        note: j['note'] as String?,
      );
}

class WorkstationRow {
  const WorkstationRow({
    required this.id,
    required this.factoryId,
    required this.code,
    required this.name,
    this.type,
    this.active = true,
  });
  final String id;
  final String factoryId;
  final String code;
  final String name;
  final String? type;
  final bool active;

  factory WorkstationRow.fromJson(Map<String, dynamic> j) => WorkstationRow(
        id: j['id'] as String,
        factoryId: j['factoryId'] as String,
        code: j['code'] as String,
        name: j['name'] as String,
        type: j['type'] as String?,
        active: (j['active'] as bool?) ?? true,
      );
}

class DowntimeCategory {
  const DowntimeCategory({
    required this.id,
    required this.code,
    required this.name,
    this.planned = false,
    this.active = true,
  });
  final String id;
  final String code;
  final String name;
  final bool planned;
  final bool active;

  factory DowntimeCategory.fromJson(Map<String, dynamic> j) => DowntimeCategory(
        id: j['id'] as String,
        code: j['code'] as String,
        name: j['name'] as String,
        planned: (j['planned'] as bool?) ?? false,
        active: (j['active'] as bool?) ?? true,
      );
}

class DowntimeEvent {
  const DowntimeEvent({
    required this.id,
    required this.factoryId,
    required this.workstationId,
    required this.workstationCode,
    this.woId,
    this.woNo,
    required this.categoryCode,
    this.planned = false,
    this.reason,
    required this.startedAt,
    this.endedAt,
    this.durationSeconds,
  });
  final String id;
  final String factoryId;
  final String workstationId;
  final String workstationCode;
  final String? woId;
  final String? woNo;
  final String categoryCode;
  final bool planned;
  final String? reason;
  final String startedAt;
  final String? endedAt;
  final int? durationSeconds;

  bool get isOpen => endedAt == null;

  factory DowntimeEvent.fromJson(Map<String, dynamic> j) => DowntimeEvent(
        id: j['id'] as String,
        factoryId: j['factoryId'] as String,
        workstationId: j['workstationId'] as String,
        workstationCode: j['workstationCode'] as String,
        woId: j['woId'] as String?,
        woNo: j['woNo'] as String?,
        categoryCode: j['categoryCode'] as String,
        planned: (j['planned'] as bool?) ?? false,
        reason: j['reason'] as String?,
        startedAt: j['startedAt'] as String,
        endedAt: j['endedAt'] as String?,
        durationSeconds: (j['durationSeconds'] as num?)?.toInt(),
      );
}

class StationShift {
  const StationShift({
    required this.id,
    required this.code,
    required this.name,
    required this.startTime,
    required this.endTime,
  });
  final String id;
  final String code;
  final String name;
  final String startTime;
  final String endTime;

  factory StationShift.fromJson(Map<String, dynamic> j) => StationShift(
        id: j['id'] as String,
        code: j['code'] as String,
        name: j['name'] as String,
        startTime: j['startTime'] as String,
        endTime: j['endTime'] as String,
      );
}

class StationWorkOrder {
  const StationWorkOrder({
    required this.id,
    required this.no,
    required this.itemId,
    required this.itemCode,
    required this.itemName,
    required this.plannedQty,
    required this.completedBaseQty,
    required this.scrapQty,
    required this.uom,
    required this.status,
    required this.priority,
    this.outputWarehouseId,
    required this.operationSeq,
    required this.operationName,
  });
  final String id;
  final String no;
  final String itemId;
  final String itemCode;
  final String itemName;
  final num plannedQty;
  final num completedBaseQty;
  final num scrapQty;
  final String uom;
  final String status;
  final int priority;
  final String? outputWarehouseId;
  final int operationSeq;
  final String operationName;

  factory StationWorkOrder.fromJson(Map<String, dynamic> j) => StationWorkOrder(
        id: j['id'] as String,
        no: j['no'] as String,
        itemId: j['itemId'] as String,
        itemCode: j['itemCode'] as String,
        itemName: j['itemName'] as String,
        plannedQty: j['plannedQty'] as num,
        completedBaseQty: (j['completedBaseQty'] as num?) ?? 0,
        scrapQty: (j['scrapQty'] as num?) ?? 0,
        uom: j['uom'] as String,
        status: j['status'] as String,
        priority: (j['priority'] as num?)?.toInt() ?? 5,
        outputWarehouseId: j['outputWarehouseId'] as String?,
        operationSeq: (j['operationSeq'] as num?)?.toInt() ?? 10,
        operationName: (j['operationName'] as String?) ?? '',
      );
}

class StationView {
  const StationView({
    required this.workstation,
    this.currentShift,
    this.workOrders = const [],
    this.openDowntime,
    this.downtimeCategories = const [],
  });
  final WorkstationRow workstation;
  final StationShift? currentShift;
  final List<StationWorkOrder> workOrders;
  final DowntimeEvent? openDowntime;
  final List<DowntimeCategory> downtimeCategories;

  factory StationView.fromJson(Map<String, dynamic> j) => StationView(
        workstation: WorkstationRow.fromJson(j['workstation'] as Map<String, dynamic>),
        currentShift: j['currentShift'] == null ? null : StationShift.fromJson(j['currentShift'] as Map<String, dynamic>),
        workOrders: ((j['workOrders'] as List?) ?? const [])
            .map((e) => StationWorkOrder.fromJson(e as Map<String, dynamic>))
            .toList(),
        openDowntime: j['openDowntime'] == null ? null : DowntimeEvent.fromJson(j['openDowntime'] as Map<String, dynamic>),
        downtimeCategories: ((j['downtimeCategories'] as List?) ?? const [])
            .map((e) => DowntimeCategory.fromJson(e as Map<String, dynamic>))
            .toList(),
      );
}

class NotificationItem {
  const NotificationItem({
    required this.id,
    this.factoryId,
    required this.type,
    required this.title,
    required this.body,
    this.entityType,
    this.entityId,
    this.readAt,
    required this.createdAt,
  });
  final String id;
  final String? factoryId;
  final String type;
  final String title;
  final String body;
  final String? entityType;
  final String? entityId;
  final String? readAt;
  final String createdAt;

  bool get isUnread => readAt == null;

  factory NotificationItem.fromJson(Map<String, dynamic> j) => NotificationItem(
        id: j['id'] as String,
        factoryId: j['factoryId'] as String?,
        type: j['type'] as String,
        title: j['title'] as String,
        body: j['body'] as String,
        entityType: j['entityType'] as String?,
        entityId: j['entityId'] as String?,
        readAt: j['readAt'] as String?,
        createdAt: j['createdAt'] as String,
      );
}

class QcDefectCode {
  const QcDefectCode({
    required this.id,
    required this.code,
    required this.name,
    this.category,
    required this.defaultSeverity,
    required this.active,
  });

  final String id;
  final String code;
  final String name;
  final String? category;
  final String defaultSeverity;
  final bool active;

  factory QcDefectCode.fromJson(Map<String, dynamic> j) => QcDefectCode(
        id: j['id'] as String,
        code: j['code'] as String,
        name: j['name'] as String,
        category: j['category'] as String?,
        defaultSeverity: (j['defaultSeverity'] as String?) ?? 'MINOR',
        active: (j['active'] as bool?) ?? true,
      );
}

class QcChecklistEntry {
  const QcChecklistEntry({
    required this.checklistItemId,
    required this.seq,
    required this.description,
    required this.checkType,
    this.specMin,
    this.specMax,
    this.uom,
    required this.critical,
    required this.required,
    this.resultId,
    this.valueText,
    this.valueNumeric,
    this.result,
    this.note,
    this.recordedBy,
    this.recordedAt,
  });

  final String checklistItemId;
  final int seq;
  final String description;
  final String checkType;
  final double? specMin;
  final double? specMax;
  final String? uom;
  final bool critical;
  final bool required;
  final String? resultId;
  final String? valueText;
  final double? valueNumeric;
  final String? result;
  final String? note;
  final String? recordedBy;
  final String? recordedAt;

  factory QcChecklistEntry.fromJson(Map<String, dynamic> j) => QcChecklistEntry(
        checklistItemId: j['checklistItemId'] as String,
        seq: (j['seq'] as num).toInt(),
        description: j['description'] as String,
        checkType: j['checkType'] as String,
        specMin: (j['specMin'] as num?)?.toDouble(),
        specMax: (j['specMax'] as num?)?.toDouble(),
        uom: j['uom'] as String?,
        critical: (j['critical'] as bool?) ?? false,
        required: (j['required'] as bool?) ?? true,
        resultId: j['resultId'] as String?,
        valueText: j['valueText'] as String?,
        valueNumeric: (j['valueNumeric'] as num?)?.toDouble(),
        result: j['result'] as String?,
        note: j['note'] as String?,
        recordedBy: j['recordedBy'] as String?,
        recordedAt: j['recordedAt'] as String?,
      );
}

class QcDefectRow {
  const QcDefectRow({
    required this.id,
    required this.defectCodeId,
    required this.defectCode,
    required this.defectName,
    required this.qty,
    required this.severity,
    this.note,
    this.recordedBy,
    required this.recordedAt,
  });

  final String id;
  final String defectCodeId;
  final String defectCode;
  final String defectName;
  final int qty;
  final String severity;
  final String? note;
  final String? recordedBy;
  final String recordedAt;

  factory QcDefectRow.fromJson(Map<String, dynamic> j) => QcDefectRow(
        id: j['id'] as String,
        defectCodeId: j['defectCodeId'] as String,
        defectCode: j['defectCode'] as String,
        defectName: j['defectName'] as String,
        qty: (j['qty'] as num).toInt(),
        severity: (j['severity'] as String?) ?? 'MINOR',
        note: j['note'] as String?,
        recordedBy: j['recordedBy'] as String?,
        recordedAt: j['recordedAt'] as String,
      );
}

class QcAttachmentRow {
  const QcAttachmentRow({
    required this.id,
    required this.ownerType,
    required this.ownerId,
    required this.fileName,
    required this.contentType,
    required this.sizeBytes,
    required this.sha256,
    required this.capturedAt,
    this.capturedBy,
  });

  final String id;
  final String ownerType;
  final String ownerId;
  final String fileName;
  final String contentType;
  final int sizeBytes;
  final String sha256;
  final String capturedAt;
  final String? capturedBy;

  factory QcAttachmentRow.fromJson(Map<String, dynamic> j) => QcAttachmentRow(
        id: j['id'] as String,
        ownerType: j['ownerType'] as String,
        ownerId: j['ownerId'] as String,
        fileName: j['fileName'] as String,
        contentType: j['contentType'] as String,
        sizeBytes: (j['sizeBytes'] as num).toInt(),
        sha256: j['sha256'] as String,
        capturedAt: j['capturedAt'] as String,
        capturedBy: j['capturedBy'] as String?,
      );
}

class QcInspectionSummary {
  const QcInspectionSummary({
    required this.id,
    required this.no,
    required this.factoryId,
    required this.inspectionType,
    required this.subjectType,
    required this.subjectId,
    this.itemId,
    this.itemCode,
    this.itemName,
    this.lotId,
    this.lotNo,
    required this.status,
    this.planCode,
    this.planVersion,
    required this.startedAt,
    this.completedAt,
  });

  final String id;
  final String no;
  final String factoryId;
  final String inspectionType;
  final String subjectType;
  final String subjectId;
  final String? itemId;
  final String? itemCode;
  final String? itemName;
  final String? lotId;
  final String? lotNo;
  final String status;
  final String? planCode;
  final int? planVersion;
  final String startedAt;
  final String? completedAt;

  bool get isTerminal => status == 'PASSED' || status == 'FAILED' || status == 'CONDITIONAL';

  factory QcInspectionSummary.fromJson(Map<String, dynamic> j) => QcInspectionSummary(
        id: j['id'] as String,
        no: j['no'] as String,
        factoryId: j['factoryId'] as String,
        inspectionType: j['inspectionType'] as String,
        subjectType: j['subjectType'] as String,
        subjectId: j['subjectId'] as String,
        itemId: j['itemId'] as String?,
        itemCode: j['itemCode'] as String?,
        itemName: j['itemName'] as String?,
        lotId: j['lotId'] as String?,
        lotNo: j['lotNo'] as String?,
        status: j['status'] as String,
        planCode: j['planCode'] as String?,
        planVersion: (j['planVersion'] as num?)?.toInt(),
        startedAt: j['startedAt'] as String,
        completedAt: j['completedAt'] as String?,
      );
}

class QcInspectionDetail {
  const QcInspectionDetail({
    required this.id,
    required this.no,
    required this.factoryId,
    this.planId,
    this.planCode,
    this.planVersion,
    required this.inspectionType,
    required this.subjectType,
    required this.subjectId,
    this.itemId,
    this.itemCode,
    this.itemName,
    this.lotId,
    this.lotNo,
    this.lotStatus,
    this.lotExpiresAt,
    required this.sampleQty,
    this.uom,
    required this.status,
    this.inspectorId,
    required this.startedAt,
    this.completedAt,
    this.decisionNote,
    this.duplicate = false,
    this.checklist = const [],
    this.defects = const [],
    this.attachments = const [],
  });

  final String id;
  final String no;
  final String factoryId;
  final String? planId;
  final String? planCode;
  final int? planVersion;
  final String inspectionType;
  final String subjectType;
  final String subjectId;
  final String? itemId;
  final String? itemCode;
  final String? itemName;
  final String? lotId;
  final String? lotNo;
  final String? lotStatus;
  final String? lotExpiresAt;
  final double sampleQty;
  final String? uom;
  final String status;
  final String? inspectorId;
  final String startedAt;
  final String? completedAt;
  final String? decisionNote;
  final bool duplicate;
  final List<QcChecklistEntry> checklist;
  final List<QcDefectRow> defects;
  final List<QcAttachmentRow> attachments;

  bool get isTerminal => status == 'PASSED' || status == 'FAILED' || status == 'CONDITIONAL';

  factory QcInspectionDetail.fromJson(Map<String, dynamic> j) => QcInspectionDetail(
        id: j['id'] as String,
        no: j['no'] as String,
        factoryId: j['factoryId'] as String,
        planId: j['planId'] as String?,
        planCode: j['planCode'] as String?,
        planVersion: (j['planVersion'] as num?)?.toInt(),
        inspectionType: j['inspectionType'] as String,
        subjectType: j['subjectType'] as String,
        subjectId: j['subjectId'] as String,
        itemId: j['itemId'] as String?,
        itemCode: j['itemCode'] as String?,
        itemName: j['itemName'] as String?,
        lotId: j['lotId'] as String?,
        lotNo: j['lotNo'] as String?,
        lotStatus: j['lotStatus'] as String?,
        lotExpiresAt: j['lotExpiresAt'] as String?,
        sampleQty: (j['sampleQty'] as num).toDouble(),
        uom: j['uom'] as String?,
        status: j['status'] as String,
        inspectorId: j['inspectorId'] as String?,
        startedAt: j['startedAt'] as String,
        completedAt: j['completedAt'] as String?,
        decisionNote: j['decisionNote'] as String?,
        duplicate: (j['duplicate'] as bool?) ?? false,
        checklist: ((j['checklist'] as List?) ?? const [])
            .map((e) => QcChecklistEntry.fromJson(e as Map<String, dynamic>))
            .toList(),
        defects: ((j['defects'] as List?) ?? const [])
            .map((e) => QcDefectRow.fromJson(e as Map<String, dynamic>))
            .toList(),
        attachments: ((j['attachments'] as List?) ?? const [])
            .map((e) => QcAttachmentRow.fromJson(e as Map<String, dynamic>))
            .toList(),
      );
}

class PoReceivingLine {
  const PoReceivingLine({
    required this.id,
    required this.lineNo,
    required this.itemId,
    required this.itemCode,
    required this.itemName,
    required this.uom,
    required this.qty,
    required this.openBase,
    required this.baseUom,
  });
  final String id;
  final int lineNo;
  final String itemId;
  final String itemCode;
  final String itemName;
  final String uom;
  final double qty;
  final double openBase;
  final String baseUom;

  factory PoReceivingLine.fromJson(Map<String, dynamic> j) => PoReceivingLine(
        id: j['id'] as String,
        lineNo: (j['lineNo'] as num).toInt(),
        itemId: j['itemId'] as String,
        itemCode: j['itemCode'] as String,
        itemName: j['itemName'] as String,
        uom: j['uom'] as String,
        qty: (j['qty'] as num).toDouble(),
        openBase: (j['openBase'] as num).toDouble(),
        baseUom: j['baseUom'] as String,
      );
}

class PoReceivingView {
  const PoReceivingView({
    required this.id,
    required this.no,
    required this.factoryId,
    required this.supplierId,
    required this.supplierCode,
    required this.status,
    required this.lines,
  });
  final String id;
  final String no;
  final String factoryId;
  final String supplierId;
  final String supplierCode;
  final String status;
  final List<PoReceivingLine> lines;

  factory PoReceivingView.fromJson(Map<String, dynamic> j) => PoReceivingView(
        id: j['id'] as String,
        no: j['no'] as String,
        factoryId: j['factoryId'] as String,
        supplierId: j['supplierId'] as String,
        supplierCode: j['supplierCode'] as String,
        status: j['status'] as String,
        lines: ((j['lines'] as List?) ?? const [])
            .map((e) => PoReceivingLine.fromJson(e as Map<String, dynamic>))
            .toList(),
      );
}

class GoodsReceiptSummary {
  const GoodsReceiptSummary({
    required this.id,
    required this.no,
    required this.warehouseId,
    required this.status,
    required this.lineCount,
    this.supplierCode,
  });
  final String id;
  final String no;
  final String warehouseId;
  final String status;
  final int lineCount;
  final String? supplierCode;

  factory GoodsReceiptSummary.fromJson(Map<String, dynamic> j) => GoodsReceiptSummary(
        id: j['id'] as String,
        no: j['no'] as String,
        warehouseId: j['warehouseId'] as String,
        status: j['status'] as String,
        lineCount: (j['lineCount'] as num?)?.toInt() ?? 0,
        supplierCode: j['supplierCode'] as String?,
      );
}

class PutawayTaskRow {
  const PutawayTaskRow({
    required this.id,
    required this.no,
    required this.warehouseId,
    required this.palletId,
    required this.palletCode,
    this.fromBinId,
    required this.toBinId,
    required this.status,
  });
  final String id;
  final String no;
  final String warehouseId;
  final String palletId;
  final String palletCode;
  final String? fromBinId;
  final String toBinId;
  final String status;

  factory PutawayTaskRow.fromJson(Map<String, dynamic> j) => PutawayTaskRow(
        id: j['id'] as String,
        no: j['no'] as String,
        warehouseId: j['warehouseId'] as String,
        palletId: j['palletId'] as String,
        palletCode: j['palletCode'] as String,
        fromBinId: j['fromBinId'] as String?,
        toBinId: j['toBinId'] as String,
        status: j['status'] as String,
      );
}

class PalletRow {
  const PalletRow({
    required this.id,
    required this.code,
    required this.warehouseId,
    this.binId,
    required this.status,
    required this.contentCount,
  });
  final String id;
  final String code;
  final String warehouseId;
  final String? binId;
  final String status;
  final int contentCount;

  factory PalletRow.fromJson(Map<String, dynamic> j) => PalletRow(
        id: j['id'] as String,
        code: j['code'] as String,
        warehouseId: j['warehouseId'] as String,
        binId: j['binId'] as String?,
        status: j['status'] as String,
        contentCount: (j['contentCount'] as num?)?.toInt() ?? 0,
      );
}

class PalletLabelPayload {
  const PalletLabelPayload({
    required this.code,
    required this.barcodeText,
    required this.human,
    required this.copies,
    required this.format,
  });
  final String code;
  final String barcodeText;
  final String human;
  final int copies;
  final String format;

  factory PalletLabelPayload.fromJson(Map<String, dynamic> j) => PalletLabelPayload(
        code: j['code'] as String,
        barcodeText: j['barcodeText'] as String,
        human: j['human'] as String,
        copies: (j['copies'] as num).toInt(),
        format: j['format'] as String,
      );
}

class TransferSummaryRow {
  const TransferSummaryRow({
    required this.id,
    required this.no,
    required this.fromWarehouseId,
    required this.toWarehouseId,
    required this.status,
    required this.lineCount,
    this.reason,
  });
  final String id;
  final String no;
  final String fromWarehouseId;
  final String toWarehouseId;
  final String status;
  final int lineCount;
  final String? reason;

  factory TransferSummaryRow.fromJson(Map<String, dynamic> j) => TransferSummaryRow(
        id: j['id'] as String,
        no: j['no'] as String,
        fromWarehouseId: j['fromWarehouseId'] as String,
        toWarehouseId: j['toWarehouseId'] as String,
        status: j['status'] as String,
        lineCount: (j['lineCount'] as num?)?.toInt() ?? 0,
        reason: j['reason'] as String?,
      );
}

class StockCountSummaryRow {
  const StockCountSummaryRow({
    required this.id,
    required this.no,
    required this.warehouseId,
    required this.countType,
    required this.status,
    required this.lineCount,
    this.reason,
  });
  final String id;
  final String no;
  final String warehouseId;
  final String countType;
  final String status;
  final int lineCount;
  final String? reason;

  factory StockCountSummaryRow.fromJson(Map<String, dynamic> j) => StockCountSummaryRow(
        id: j['id'] as String,
        no: j['no'] as String,
        warehouseId: j['warehouseId'] as String,
        countType: j['countType'] as String,
        status: j['status'] as String,
        lineCount: (j['lineCount'] as num?)?.toInt() ?? 0,
        reason: j['reason'] as String?,
      );
}

class StockCountLineRow {
  const StockCountLineRow({
    required this.lineNo,
    required this.itemId,
    required this.itemCode,
    this.binId,
    this.lotId,
    this.lotNo,
    required this.inventoryClass,
    required this.systemQty,
    this.countedQty,
    this.varianceQty,
    required this.uom,
  });
  final int lineNo;
  final String itemId;
  final String itemCode;
  final String? binId;
  final String? lotId;
  final String? lotNo;
  final String inventoryClass;
  final double systemQty;
  final double? countedQty;
  final double? varianceQty;
  final String uom;

  factory StockCountLineRow.fromJson(Map<String, dynamic> j) => StockCountLineRow(
        lineNo: (j['lineNo'] as num).toInt(),
        itemId: j['itemId'] as String,
        itemCode: j['itemCode'] as String,
        binId: j['binId'] as String?,
        lotId: j['lotId'] as String?,
        lotNo: j['lotNo'] as String?,
        inventoryClass: j['inventoryClass'] as String,
        systemQty: (j['systemQty'] as num).toDouble(),
        countedQty: (j['countedQty'] as num?)?.toDouble(),
        varianceQty: (j['varianceQty'] as num?)?.toDouble(),
        uom: j['uom'] as String,
      );
}

class StockCountDetailRow {
  const StockCountDetailRow({
    required this.id,
    required this.no,
    required this.warehouseId,
    required this.countType,
    required this.status,
    required this.lines,
  });
  final String id;
  final String no;
  final String warehouseId;
  final String countType;
  final String status;
  final List<StockCountLineRow> lines;

  factory StockCountDetailRow.fromJson(Map<String, dynamic> j) => StockCountDetailRow(
        id: j['id'] as String,
        no: j['no'] as String,
        warehouseId: j['warehouseId'] as String,
        countType: j['countType'] as String,
        status: j['status'] as String,
        lines: ((j['lines'] as List?) ?? const [])
            .map((e) => StockCountLineRow.fromJson(e as Map<String, dynamic>))
            .toList(),
      );
}

class ApprovalInboxItem {
  const ApprovalInboxItem({
    required this.id,
    required this.docType,
    required this.docId,
    required this.docNo,
    this.factoryId,
    this.warehouseId,
    required this.requestedBy,
    required this.requestedAt,
    required this.status,
    required this.currentStepNo,
    this.activeStepName,
    this.activeStepMode,
    required this.approvalsSoFar,
    required this.minApprovals,
    this.metrics = const {},
  });
  final String id;
  final String docType;
  final String docId;
  final String docNo;
  final String? factoryId;
  final String? warehouseId;
  final String requestedBy;
  final String requestedAt;
  final String status;
  final int currentStepNo;
  final String? activeStepName;
  final String? activeStepMode;
  final int approvalsSoFar;
  final int minApprovals;
  final Map<String, dynamic> metrics;

  factory ApprovalInboxItem.fromJson(Map<String, dynamic> j) => ApprovalInboxItem(
        id: j['id'] as String,
        docType: j['docType'] as String,
        docId: j['docId'] as String,
        docNo: j['docNo'] as String,
        factoryId: j['factoryId'] as String?,
        warehouseId: j['warehouseId'] as String?,
        requestedBy: j['requestedBy'] as String,
        requestedAt: j['requestedAt'] as String,
        status: j['status'] as String,
        currentStepNo: (j['currentStepNo'] as num).toInt(),
        activeStepName: j['activeStepName'] as String?,
        activeStepMode: j['activeStepMode'] as String?,
        approvalsSoFar: (j['approvalsSoFar'] as num?)?.toInt() ?? 0,
        minApprovals: (j['minApprovals'] as num?)?.toInt() ?? 1,
        metrics: j['metrics'] is Map ? Map<String, dynamic>.from(j['metrics'] as Map) : const {},
      );
}

class ApprovalStepItem {
  const ApprovalStepItem({
    required this.id,
    required this.stepNo,
    required this.name,
    required this.mode,
    required this.status,
    required this.minApprovals,
  });
  final String id;
  final int stepNo;
  final String name;
  final String mode;
  final String status;
  final int minApprovals;

  factory ApprovalStepItem.fromJson(Map<String, dynamic> j) => ApprovalStepItem(
        id: j['id'] as String,
        stepNo: (j['stepNo'] as num).toInt(),
        name: j['name'] as String,
        mode: j['mode'] as String,
        status: j['status'] as String,
        minApprovals: (j['minApprovals'] as num?)?.toInt() ?? 1,
      );
}

class ApprovalRequestDetail {
  const ApprovalRequestDetail({
    required this.id,
    required this.docType,
    required this.docId,
    required this.docNo,
    required this.status,
    required this.currentStepNo,
    this.steps = const [],
  });
  final String id;
  final String docType;
  final String docId;
  final String docNo;
  final String status;
  final int currentStepNo;
  final List<ApprovalStepItem> steps;

  factory ApprovalRequestDetail.fromJson(Map<String, dynamic> j) => ApprovalRequestDetail(
        id: j['id'] as String,
        docType: j['docType'] as String,
        docId: j['docId'] as String,
        docNo: j['docNo'] as String,
        status: j['status'] as String,
        currentStepNo: (j['currentStepNo'] as num).toInt(),
        steps: ((j['steps'] as List?) ?? const [])
            .map((e) => ApprovalStepItem.fromJson(e as Map<String, dynamic>))
            .toList(),
      );
}
