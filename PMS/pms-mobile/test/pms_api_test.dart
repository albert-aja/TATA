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

  test('422 -> BusinessError with server message', () async {
    final api = apiWith(FakeAdapter((_) => json(422, {'message': 'Insufficient stock'})));
    await expectLater(
        api.me(), throwsA(isA<BusinessError>().having((e) => e.message, 'message', 'Insufficient stock')));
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
}
