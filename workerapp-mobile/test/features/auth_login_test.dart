import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'package:sms_mobile/core/network/supabase_auth.dart';
import 'package:sms_mobile/core/storage/token_storage.dart';
import 'package:sms_mobile/features/auth/providers/auth_provider.dart';

import '../support/fake_auth.dart';

void main() {
  setUp(() => SharedPreferences.setMockInitialValues({}));

  ProviderContainer container(SupabaseAuth auth, {int meStatus = 200}) {
    final result = ProviderContainer(
      overrides: [
        supabaseAuthProvider.overrideWithValue(auth),
        apiClientProvider.overrideWithValue(fakeMeClient(status: meStatus)),
      ],
    );
    addTearDown(result.dispose);
    return result;
  }

  Future<bool> login(ProviderContainer c) =>
      c.read(authProvider.notifier).login('driver@sms.test', 'secret');

  test('wrong password is rejected and nothing is stored', () async {
    final c = container(FakeSupabaseAuth(reject: true));

    expect(await login(c), isFalse);
    expect(c.read(authProvider).isAuthenticated, isFalse);
    expect(await TokenStorage.getToken(), isNull);
  });

  test('account without an employee record is rejected', () async {
    final c = container(FakeSupabaseAuth(), meStatus: 401);

    expect(await login(c), isFalse);
    expect(c.read(authProvider).isAuthenticated, isFalse);
    expect(await TokenStorage.getToken(), isNull);
  });

  test('valid login takes roles from the server, not the email', () async {
    final c = container(FakeSupabaseAuth());

    expect(await login(c), isTrue);
    expect(c.read(authProvider).user!.roles, ['SURVEYOR']);
    expect(await TokenStorage.getToken(), 'access-1');
  });

  test('expired access token is refreshed once and the call retried', () async {
    await TokenStorage.saveToken('stale');
    await TokenStorage.saveRefreshToken('refresh-1');
    final client = fakeMeClient(acceptToken: 'access-2', auth: FakeSupabaseAuth());

    final response = await client.dio.get('/api/me');

    expect(response.statusCode, 200);
    expect(await TokenStorage.getToken(), 'access-2');
  });

  test('missing Supabase settings fail closed', () async {
    expect(
      () => SupabaseAuth(url: '', anonKey: '').signIn('a@b.c', 'x'),
      throwsStateError,
    );
  });
}
