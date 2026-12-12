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
  final String? warehouseId;
  final String? binId;
  final String? lotNo;

  factory StockRow.fromJson(Map<String, dynamic> j) => StockRow(
        itemId: j['itemId'] as String,
        itemCode: j['itemCode'] as String,
        itemName: j['itemName'] as String,
        baseUom: j['baseUom'] as String,
        inventoryClass: j['inventoryClass'] as String,
        qtyOnHand: j['qtyOnHand'] as num,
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
