import 'dart:convert';
import 'dart:typed_data';

import 'package:dio/dio.dart';

import 'package:sms_mobile/core/network/api_client.dart';
import 'package:sms_mobile/core/network/supabase_auth.dart';

class FakeSupabaseAuth extends SupabaseAuth {
  FakeSupabaseAuth({this.reject = false}) : super(url: 'x', anonKey: 'x');

  final bool reject;

  @override
  Future<SupabaseSession> signIn(String email, String password) async {
    if (reject) throw Exception('invalid_grant');
    return const SupabaseSession('access-1', 'refresh-1');
  }

  @override
  Future<SupabaseSession> refresh(String refreshToken) async =>
      const SupabaseSession('access-2', 'refresh-2');
}

/// Serves only /api/me; every other request behaves as offline.
class _MeAdapter implements HttpClientAdapter {
  _MeAdapter(this.status, this.acceptToken);

  final int status;
  final String? acceptToken;

  @override
  Future<ResponseBody> fetch(
    RequestOptions options,
    Stream<Uint8List>? requestStream,
    Future<void>? cancelFuture,
  ) async {
    if (options.path != '/api/me') {
      throw DioException.connectionError(
        requestOptions: options,
        reason: 'offline',
      );
    }
    final expired =
        acceptToken != null &&
        options.headers['Authorization'] != 'Bearer $acceptToken';
    return ResponseBody.fromString(
      jsonEncode({
        'employeeId': 'emp-0001',
        'fullName': 'Test Worker',
        'storeIds': ['store-01'],
        'roleCodes': ['SURVEYOR'],
        'permissionCodes': ['SURVEY_MANAGE'],
      }),
      expired ? 401 : status,
      headers: {
        Headers.contentTypeHeader: [Headers.jsonContentType],
      },
    );
  }

  @override
  void close({bool force = false}) {}
}

ApiClient fakeMeClient({
  int status = 200,
  String? acceptToken,
  SupabaseAuth? auth,
}) =>
    ApiClient(auth: auth)
      ..dio.httpClientAdapter = _MeAdapter(status, acceptToken);
