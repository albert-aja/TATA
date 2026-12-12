import 'dart:io';

import 'package:supabase_flutter/supabase_flutter.dart';

import '../network/api_error.dart';

/// Sign-in provider. Same Supabase project as pms-web. Faked in tests.
abstract class AuthGateway {
  /// Throws [BusinessError] for bad credentials and [NetworkError] when offline.
  Future<void> signIn(String email, String password);
  Future<void> signOut();
  Future<String?> accessToken();
}

class SupabaseAuthGateway implements AuthGateway {
  SupabaseClient get _client => Supabase.instance.client;

  @override
  Future<void> signIn(String email, String password) async {
    try {
      await _client.auth.signInWithPassword(email: email, password: password);
    } on AuthRetryableFetchException {
      throw const NetworkError('No connection');
    } on SocketException {
      throw const NetworkError('No connection');
    } on AuthException {
      throw const BusinessError(400, 'Invalid email or password');
    }
  }

  @override
  Future<void> signOut() => _client.auth.signOut();

  @override
  Future<String?> accessToken() async => _client.auth.currentSession?.accessToken;
}
