import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../network/api_error.dart';
import '../network/models.dart';
import '../providers.dart';

enum AuthStatus { signedOut, loading, signedIn }

class AuthState {
  const AuthState(this.status, {this.me, this.error});
  final AuthStatus status;
  final Me? me;
  final String? error;
}

class AuthController extends Notifier<AuthState> {
  @override
  AuthState build() => const AuthState(AuthStatus.signedOut);

  Future<void> signIn(String email, String password) async {
    state = const AuthState(AuthStatus.loading);
    final gateway = ref.read(authGatewayProvider);
    try {
      await gateway.signIn(email.trim(), password);
      final me = await ref.read(apiProvider).me();
      state = AuthState(AuthStatus.signedIn, me: me);
    } catch (e) {
      final err = ApiError.from(e);
      await gateway.signOut();
      state = AuthState(AuthStatus.signedOut, error: err is UnauthorizedError ? 'Not a PMS staff account' : err.message);
    }
  }

  Future<void> signOut({bool wipeQueue = true}) async {
    await ref.read(authGatewayProvider).signOut();
    if (wipeQueue) {
      await ref.read(commandStoreProvider).clear();
    }
    state = const AuthState(AuthStatus.signedOut);
  }

  /// Call when any API call returns 401. Leaves queued offline work intact for re-authentication.
  Future<void> onUnauthorized() => signOut(wipeQueue: false);
}

final authControllerProvider = NotifierProvider<AuthController, AuthState>(AuthController.new);
