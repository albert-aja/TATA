import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pms_mobile/app/app.dart';
import 'package:pms_mobile/core/auth/auth_controller.dart';
import 'package:pms_mobile/core/auth/auth_gateway.dart';
import 'package:pms_mobile/core/network/models.dart';
import 'package:pms_mobile/core/network/pms_api.dart';
import 'package:pms_mobile/core/offline/command_store.dart';
import 'package:pms_mobile/core/providers.dart';

class FakeApi implements PmsApi {
  FakeApi({
    this.meResult = const Me(fullName: 'Ani', permissions: {'INV_VIEW'}),
    this.serialRows = const [],
    this.lotRows = const [],
    this.itemRows = const [],
    this.stockRows = const [],
  });

  Me meResult;
  List<SerialRow> serialRows;
  List<LotRow> lotRows;
  List<ItemRow> itemRows;
  List<StockRow> stockRows;
  int calls = 0;
  final List<String> adjustmentCommandIds = [];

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
}) async {
  final store = InMemoryCommandStore();
  await tester.pumpWidget(ProviderScope(
    overrides: [
      authGatewayProvider.overrideWithValue(gateway ?? FakeGateway()),
      apiProvider.overrideWithValue(api),
      commandStoreProvider.overrideWithValue(store),
      if (signedInAs != null) authControllerProvider.overrideWith(() => PresetAuth(signedInAs)),
    ],
    child: const PmsApp(watchConnectivity: false),
  ));
  await tester.pumpAndSettle();
  return store;
}

const staff = Me(fullName: 'Ani', permissions: {'INV_VIEW'});
const adjuster = Me(
  fullName: 'Budi',
  permissions: {'INV_VIEW', 'INV_ADJUST'},
  grants: [MeGrant(roleCode: 'FACTORY_MANAGER', scopeType: 'WAREHOUSE', scopeId: 'w1')],
);

const widgetItem = ItemRow(id: 'i1', code: 'RM-001', name: 'Steel sheet', baseUom: 'KG');
const widgetStock = StockRow(
  itemId: 'i1',
  itemCode: 'RM-001',
  itemName: 'Steel sheet',
  baseUom: 'KG',
  inventoryClass: 'RAW',
  qtyOnHand: 12.5,
  warehouseId: 'w1',
);

Future<void> lookup(WidgetTester tester, String code) async {
  await tester.enterText(find.byType(TextField).first, code);
  await tester.tap(find.text('Search'));
  await tester.pumpAndSettle();
}
