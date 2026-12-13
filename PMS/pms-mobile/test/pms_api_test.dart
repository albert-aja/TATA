import 'dart:convert';
import 'dart:typed_data';

import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pms_mobile/core/config/app_config.dart';
import 'package:pms_mobile/core/network/api_error.dart';
import 'package:pms_mobile/core/network/pms_api.dart';

class FakeAdapter implements HttpClientAdapter {
  FakeAdapter(this.handler);
  final ResponseBody Function(RequestOptions) handler;
  RequestOptions? last;

  @override
  Future<ResponseBody> fetch(RequestOptions options, Stream<Uint8List>? body, Future<void>? cancel) async {
    last = options;
    return handler(options);
  }

  @override
  void close({bool force = false}) {}
}

ResponseBody json(int status, Object body) => ResponseBody.fromString(
      jsonEncode(body),
      status,
      headers: {
        Headers.contentTypeHeader: ['application/json'],
      },
    );

PmsApi apiWith(FakeAdapter a) => PmsApi.create(baseUrl: 'http://x', token: () async => 'tok', adapter: a);

void main() {
  test('default API base url is the Android emulator host', () {
    expect(AppConfig.apiBaseUrl, 'http://10.0.2.2:8081');
  });

  test('me() parses permissions and sends Bearer token', () async {
    final a = FakeAdapter((_) => json(200, {
          'fullName': 'Ani',
          'permissions': ['INV_VIEW'],
          'grants': []
        }));
    final me = await apiWith(a).me();
    expect(me.can('INV_VIEW'), isTrue);
    expect(me.can('INV_ADJUST'), isFalse);
    expect(a.last!.headers['Authorization'], 'Bearer tok');
  });

  test('401 -> UnauthorizedError', () async {
    final api = apiWith(FakeAdapter((_) => json(401, {'message': 'no'})));
    await expectLater(api.me(), throwsA(isA<UnauthorizedError>()));
  });

  test('422 -> BusinessError with server message and code', () async {
    final api = apiWith(FakeAdapter((_) => json(422, {'code': 'LOT_EXPIRED', 'message': 'Lot L1 is expired'})));
    await expectLater(
      api.me(),
      throwsA(isA<BusinessError>()
          .having((e) => e.message, 'message', 'Lot L1 is expired')
          .having((e) => e.code, 'code', 'LOT_EXPIRED')),
    );
  });

  test('503, 429 and 408 -> retryable ServerError', () async {
    for (final s in [503, 429, 408]) {
      final api = apiWith(FakeAdapter((_) => json(s, {})));
      await expectLater(api.me(), throwsA(isA<ServerError>()));
    }
  });

  test('no response -> NetworkError', () {
    final e = DioException(requestOptions: RequestOptions(path: '/'), type: DioExceptionType.connectionError);
    expect(ApiError.from(e), isA<NetworkError>());
    expect(ApiError.from(e).retryable, isTrue);
  });

  test('createAdjustmentDraft sends Idempotency-Key and commandId', () async {
    final a = FakeAdapter((_) => json(201, {}));
    await apiWith(a).createAdjustmentDraft({'reason': 'r'}, commandId: 'cid-1');
    expect(a.last!.headers['Idempotency-Key'], 'cid-1');
    expect((a.last!.data as Map)['commandId'], 'cid-1');
  });

  test('stock() omits null filters', () async {
    final a = FakeAdapter((_) => json(200, []));
    await apiWith(a).stock(itemId: 'i1');
    expect(a.last!.queryParameters, {'itemId': 'i1'});
  });

  test('work order reads and trace() pass expected query parameters', () async {
    final a = FakeAdapter((o) {
      if (o.path == '/api/v1/work-orders') return json(200, []);
      if (o.path == '/api/v1/work-orders/wo1') {
        return json(200, {
          'id': 'wo1',
          'no': 'WO/F1/12/2026/0001',
          'factoryId': 'f1',
          'itemId': 'i1',
          'itemCode': 'FG-1',
          'itemName': 'Table',
          'plannedQty': 10,
          'uom': 'PCS',
          'plannedBaseQty': 10,
          'status': 'RELEASED',
          'priority': 5,
          'completedBaseQty': 0,
          'operations': [],
          'requirements': [],
        });
      }
      if (o.path == '/api/v1/work-orders/wo1/genealogy') {
        return json(200, {'workOrderId': 'wo1', 'workOrderNo': 'WO/F1/12/2026/0001', 'inputs': [], 'outputs': []});
      }
      return json(200, []);
    });
    final api = apiWith(a);
    await api.workOrders(q: 'WO/', status: 'RELEASED');
    expect(a.last!.path, '/api/v1/work-orders');
    expect(a.last!.queryParameters, {'q': 'WO/', 'status': 'RELEASED'});

    final wo = await api.workOrder('wo1');
    expect(wo.no, 'WO/F1/12/2026/0001');

    await api.workOrderGenealogy('wo1');
    expect(a.last!.path, '/api/v1/work-orders/wo1/genealogy');

    await api.workOrderDefects('wo1');
    expect(a.last!.path, '/api/v1/work-orders/wo1/defects');

    await api.trace(serialNo: 'SN-1');
    expect(a.last!.path, '/api/v1/work-orders/trace');
    expect(a.last!.queryParameters, {'serialNo': 'SN-1'});
  });

  test('all 6 work order execution writes send Idempotency-Key header', () async {
    final a = FakeAdapter((_) => json(200, {}));
    final api = apiWith(a);

    await api.startWorkOrder('wo1', commandId: 'k-start');
    expect(a.last!.path, '/api/v1/work-orders/wo1/start');
    expect(a.last!.headers['Idempotency-Key'], 'k-start');

    await api.consumeWorkOrder('wo1', {'lines': []}, commandId: 'k-consume');
    expect(a.last!.path, '/api/v1/work-orders/wo1/consumptions');
    expect(a.last!.headers['Idempotency-Key'], 'k-consume');

    await api.scrapWorkOrder('wo1', {'lines': []}, commandId: 'k-scrap');
    expect(a.last!.path, '/api/v1/work-orders/wo1/scraps');
    expect(a.last!.headers['Idempotency-Key'], 'k-scrap');

    await api.outputWorkOrder('wo1', {'qty': 2}, commandId: 'k-output');
    expect(a.last!.path, '/api/v1/work-orders/wo1/outputs');
    expect(a.last!.headers['Idempotency-Key'], 'k-output');

    await api.recordDefect('wo1', {'defectCode': 'D1', 'qty': 1}, commandId: 'k-defect');
    expect(a.last!.path, '/api/v1/work-orders/wo1/defects');
    expect(a.last!.headers['Idempotency-Key'], 'k-defect');

    await api.completeWorkOrder('wo1', commandId: 'k-complete');
    expect(a.last!.path, '/api/v1/work-orders/wo1/complete');
    expect(a.last!.headers['Idempotency-Key'], 'k-complete');
  });

  test('downtime reads and start/stop writes use expected endpoints and Idempotency-Key', () async {
    final a = FakeAdapter((o) {
      if (o.path == '/api/v1/workstations') {
        return json(200, [
          {'id': 'ws1', 'factoryId': 'fa', 'code': 'LINE-1', 'name': 'Line 1', 'type': 'LINE', 'active': true},
        ]);
      }
      if (o.path == '/api/v1/downtime-categories') {
        return json(200, [
          {'id': 'c1', 'code': 'MECH', 'name': 'Mechanical', 'planned': false, 'active': true},
        ]);
      }
      if (o.path == '/api/v1/downtime-events') {
        return json(200, [
          {'id': 'dt1', 'factoryId': 'fa', 'workstationId': 'ws1', 'workstationCode': 'LINE-1', 'categoryCode': 'MECH', 'startedAt': '2026-12-12T08:00:00Z'},
        ]);
      }
      return json(200, {});
    });
    final api = apiWith(a);
    expect((await api.workstations(active: true)).single.code, 'LINE-1');
    expect((await api.downtimeCategories(active: true)).single.code, 'MECH');
    expect((await api.downtimeEvents(workstationId: 'ws1', openOnly: true)).single.isOpen, true);

    await api.startDowntime({'workstationId': 'ws1', 'categoryCode': 'MECH'}, commandId: 'k-dt-start');
    expect(a.last!.path, '/api/v1/downtime-events/start');
    expect(a.last!.headers['Idempotency-Key'], 'k-dt-start');

    await api.stopDowntime('dt1', {}, commandId: 'k-dt-stop');
    expect(a.last!.path, '/api/v1/downtime-events/dt1/stop');
    expect(a.last!.headers['Idempotency-Key'], 'k-dt-stop');
  });

  test('stationView calls /api/v1/workstations/{id}/station', () async {
    final a = FakeAdapter((o) => json(200, {
          'workstation': {'id': 'ws1', 'factoryId': 'fa', 'code': 'LINE-1', 'name': 'Line 1', 'active': true},
          'currentShift': {'id': 's1', 'code': 'DAY', 'name': 'Day', 'startTime': '06:00:00', 'endTime': '14:00:00'},
          'workOrders': [],
          'downtimeCategories': [],
        }));
    final view = await apiWith(a).stationView('ws1');
    expect(a.last!.path, '/api/v1/workstations/ws1/station');
    expect(view.workstation.code, 'LINE-1');
    expect(view.currentShift?.code, 'DAY');
  });

  test('notifications read/unread and mark-read endpoints work as expected', () async {
    final a = FakeAdapter((o) {
      if (o.path == '/api/v1/notifications') {
        return json(200, [
          {'id': 'n1', 'factoryId': 'fa', 'type': 'LOW_STOCK', 'title': 'Low', 'body': 'Low body', 'createdAt': '2026-12-12T08:00:00Z'},
        ]);
      }
      if (o.path == '/api/v1/notifications/unread-count') return json(200, {'count': 3});
      return json(200, {});
    });
    final api = apiWith(a);
    final items = await api.notifications(unreadOnly: true);
    expect(items.single.isUnread, isTrue);
    expect(a.last!.queryParameters, {'unreadOnly': true});

    expect(await api.unreadNotificationCount(), 3);
    await api.markNotificationRead('n1');
    expect(a.last!.path, '/api/v1/notifications/n1/read');
    await api.markAllNotificationsRead();
    expect(a.last!.path, '/api/v1/notifications/read-all');
  });

  test('QC inspections, results, defects, attachments, and completion send Idempotency-Key', () async {
    final a = FakeAdapter((o) {
      if (o.path == '/api/v1/qc/defect-codes') {
        return json(200, [
          {'id': 'dc1', 'code': 'DENT', 'name': 'Surface Dent', 'defaultSeverity': 'MAJOR', 'active': true},
        ]);
      }
      if (o.path == '/api/v1/qc/inspections') {
        return json(200, [
          {
            'id': 'qci1',
            'no': 'QCI-202612-0001',
            'factoryId': 'fa',
            'inspectionType': 'INCOMING',
            'subjectType': 'GOODS_RECEIPT_LINE',
            'subjectId': 'grl1',
            'itemCode': 'RM-01',
            'itemName': 'Sheet',
            'lotNo': 'LOT-1',
            'status': 'PENDING',
            'startedAt': '2026-12-13T08:00:00Z',
          },
        ]);
      }
      if (o.path == '/api/v1/qc/inspections/qci1/defects') {
        return json(201, {
          'id': 'def1',
          'defectCodeId': 'dc1',
          'defectCode': 'DENT',
          'defectName': 'Surface Dent',
          'qty': 2,
          'severity': 'MAJOR',
          'recordedAt': '2026-12-13T08:05:00Z',
        });
      }
      if (o.path == '/api/v1/qc/inspections/qci1/attachments') {
        return json(201, {
          'id': 'att1',
          'ownerType': 'INSPECTION',
          'ownerId': 'qci1',
          'fileName': 'scratch.jpg',
          'contentType': 'image/jpeg',
          'sizeBytes': 4,
          'sha256': 'abcd',
          'capturedAt': '2026-12-13T08:06:00Z',
        });
      }
      return json(200, {
        'id': 'qci1',
        'no': 'QCI-202612-0001',
        'factoryId': 'fa',
        'inspectionType': 'INCOMING',
        'subjectType': 'GOODS_RECEIPT_LINE',
        'subjectId': 'grl1',
        'sampleQty': 5,
        'status': o.path.endsWith('/complete') ? 'PASSED' : 'IN_PROGRESS',
        'startedAt': '2026-12-13T08:00:00Z',
        'checklist': [],
        'defects': [],
        'attachments': [],
      });
    });
    final api = apiWith(a);

    final codes = await api.qcDefectCodes();
    expect(codes.single.code, 'DENT');
    expect(a.last!.path, '/api/v1/qc/defect-codes');
    expect(a.last!.queryParameters, {'active': true});

    final list = await api.qcInspections(status: 'PENDING', type: 'INCOMING');
    expect(list.single.no, 'QCI-202612-0001');
    expect(a.last!.queryParameters, {'status': 'PENDING', 'type': 'INCOMING'});

    final detail = await api.qcInspection('qci1');
    expect(detail.sampleQty, 5);

    await api.upsertQcResults('qci1', [
      {'checklistItemId': 'ci1', 'valueNumeric': 1.25},
    ], commandId: 'k-qc-res');
    expect(a.last!.path, '/api/v1/qc/inspections/qci1/results');
    expect(a.last!.headers['Idempotency-Key'], 'k-qc-res');

    final defect = await api.addQcDefect('qci1', {'defectCodeId': 'dc1', 'qty': 2}, commandId: 'k-qc-def');
    expect(defect.defectCode, 'DENT');
    expect(a.last!.path, '/api/v1/qc/inspections/qci1/defects');
    expect(a.last!.headers['Idempotency-Key'], 'k-qc-def');

    final att = await api.uploadQcAttachment(
      'qci1',
      bytes: [1, 2, 3, 4],
      fileName: 'scratch.jpg',
      contentType: 'image/jpeg',
      commandId: 'k-qc-att',
    );
    expect(att.fileName, 'scratch.jpg');
    expect(a.last!.path, '/api/v1/qc/inspections/qci1/attachments');
    expect(a.last!.headers['Idempotency-Key'], 'k-qc-att');

    final completed = await api.completeQcInspection('qci1', {'outcome': 'PASS'}, commandId: 'k-qc-done');
    expect(completed.status, 'PASSED');
    expect(a.last!.path, '/api/v1/qc/inspections/qci1/complete');
    expect(a.last!.headers['Idempotency-Key'], 'k-qc-done');
  });
}
