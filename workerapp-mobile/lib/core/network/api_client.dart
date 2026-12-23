import 'dart:io' show Platform;
import 'package:flutter/foundation.dart';
import 'package:dio/dio.dart';
import '../storage/token_storage.dart';
import 'supabase_auth.dart';


class ApiClient {
  static String get defaultBaseUrl {
    if (kIsWeb) return 'http://localhost:8080';
    try {
      if (Platform.isAndroid) return 'http://10.0.2.2:8080';
    } catch (_) {}
    return 'http://localhost:8080';
  }

  final Dio _dio;
  final SupabaseAuth _auth;

  ApiClient({String? baseUrl, SupabaseAuth? auth})
    : _auth = auth ?? SupabaseAuth(),
      _dio = Dio(
        BaseOptions(
          baseUrl: baseUrl ?? defaultBaseUrl,
          connectTimeout: const Duration(seconds: 15),
          receiveTimeout: const Duration(seconds: 15),
          headers: {
            'Content-Type': 'application/json',
            'Accept': 'application/json',
          },
        ),
      ) {
    _dio.interceptors.add(
      InterceptorsWrapper(
        onRequest: (options, handler) async {
          final token = await TokenStorage.getToken();
          if (token != null && token.isNotEmpty) {
            options.headers['Authorization'] = 'Bearer $token';
          }
          return handler.next(options);
        },
        onError: (DioException e, handler) async {
          // Access tokens are short-lived: refresh once, then repeat the call.
          if (e.response?.statusCode == 401 &&
              e.requestOptions.extra['retried'] != true &&
              await _refreshToken()) {
            e.requestOptions.extra['retried'] = true;
            try {
              return handler.resolve(await _dio.fetch(e.requestOptions));
            } on DioException catch (retryError) {
              return handler.next(retryError);
            }
          }
          return handler.next(e);
        },
      ),
    );
  }

  Future<bool> _refreshToken() async {
    try {
      final refreshToken = await TokenStorage.getRefreshToken();
      if (refreshToken == null) return false;
      final session = await _auth.refresh(refreshToken);
      await TokenStorage.saveToken(session.accessToken);
      await TokenStorage.saveRefreshToken(session.refreshToken);
      return true;
    } catch (_) {
      return false;
    }
  }

  Dio get dio => _dio;
}
