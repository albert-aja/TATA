import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../core/models/user_profile.dart';
import '../../../core/network/api_client.dart';
import '../../../core/network/supabase_auth.dart';
import '../../../core/storage/token_storage.dart';
import '../../../core/localization/worker_message.dart';

class AuthState {
  final bool isLoading;
  final UserProfile? user;
  final Object? errorMessage;

  const AuthState({this.isLoading = false, this.user, this.errorMessage});

  bool get isAuthenticated => user != null;

  AuthState copyWith({
    bool? isLoading,
    UserProfile? user,
    Object? errorMessage,
  }) {
    return AuthState(
      isLoading: isLoading ?? this.isLoading,
      user: user ?? this.user,
      errorMessage: errorMessage,
    );
  }
}

class AuthNotifier extends Notifier<AuthState> {
  @override
  AuthState build() {
    Future.microtask(() => restoreSession());
    return const AuthState();
  }

  Future<void> restoreSession() async {
    try {
      if (await TokenStorage.getToken() == null) return;
      try {
        final profile = await _fetchProfile();
        state = state.copyWith(user: profile);
      } on DioException catch (e) {
        final status = e.response?.statusCode;
        if (status == 401 || status == 403) {
          await TokenStorage.clear();
          return;
        }
        // Offline or server trouble: keep working with the cached profile.
        final profile = await TokenStorage.getProfile();
        if (profile != null) state = state.copyWith(user: profile);
      }
    } catch (_) {
      // Stay signed out
    }
  }

  Future<UserProfile> _fetchProfile() async {
    final response = await ref.read(apiClientProvider).dio.get('/api/me');
    final data = response.data as Map<String, dynamic>;
    List<String> strings(String key) =>
        (data[key] as List<dynamic>?)?.map((e) => e.toString()).toList() ?? [];
    final storeIds = strings('storeIds');
    final profile = UserProfile(
      id: data['employeeId'] as String,
      fullName: data['fullName'] as String,
      employeeNumber:
          data['employeeNumber'] as String? ??
          'EMP-${data['employeeId'].toString().substring(0, 4)}',
      email: data['email'] as String?,
      storeId: storeIds.isNotEmpty ? storeIds.first : null,
      storeName: data['storeName'] as String?,
      roles: strings('roleCodes'),
      permissions: strings('permissionCodes'),
    );
    await TokenStorage.saveProfile(profile);
    return profile;
  }

  Future<bool> login(String email, String password) async {
    state = state.copyWith(isLoading: true, errorMessage: null);
    try {
      final session = await ref
          .read(supabaseAuthProvider)
          .signIn(email, password);
      await TokenStorage.clear();
      await TokenStorage.saveToken(session.accessToken);
      await TokenStorage.saveRefreshToken(session.refreshToken);
      final profile = await _fetchProfile();
      state = state.copyWith(isLoading: false, user: profile);
      return true;
    } catch (_) {
      await TokenStorage.clear();
      state = state.copyWith(
        isLoading: false,
        errorMessage: WorkerMessage((l10n) => l10n.requestFailed),
      );
      return false;
    }
  }

  Future<void> logout() async {
    await TokenStorage.clear();
    state = const AuthState();
  }
}

final supabaseAuthProvider = Provider<SupabaseAuth>((ref) => SupabaseAuth());

final apiClientProvider = Provider<ApiClient>(
  (ref) => ApiClient(auth: ref.read(supabaseAuthProvider)),
);

final authProvider = NotifierProvider<AuthNotifier, AuthState>(
  () => AuthNotifier(),
);
