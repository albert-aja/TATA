import 'package:dio/dio.dart';

class SupabaseSession {
  const SupabaseSession(this.accessToken, this.refreshToken);

  final String accessToken;
  final String refreshToken;
}

/// Password sign-in against Supabase Auth, the same identity the backend verifies.
/// Build with --dart-define=SUPABASE_URL=... --dart-define=SUPABASE_ANON_KEY=...
class SupabaseAuth {
  SupabaseAuth({
    Dio? dio,
    this.url = const String.fromEnvironment('SUPABASE_URL'),
    this.anonKey = const String.fromEnvironment('SUPABASE_ANON_KEY'),
  }) : _dio = dio ?? Dio();

  final Dio _dio;
  final String url;
  final String anonKey;

  Future<SupabaseSession> signIn(String email, String password) =>
      _token('password', {'email': email, 'password': password});

  Future<SupabaseSession> refresh(String refreshToken) =>
      _token('refresh_token', {'refresh_token': refreshToken});

  Future<SupabaseSession> _token(
    String grantType,
    Map<String, String> body,
  ) async {
    if (url.isEmpty || anonKey.isEmpty) {
      throw StateError('SUPABASE_URL and SUPABASE_ANON_KEY are not configured');
    }
    final response = await _dio.post<Map<String, dynamic>>(
      '$url/auth/v1/token?grant_type=$grantType',
      data: body,
      options: Options(headers: {'apikey': anonKey}),
    );
    return SupabaseSession(
      response.data!['access_token'] as String,
      response.data!['refresh_token'] as String,
    );
  }
}
