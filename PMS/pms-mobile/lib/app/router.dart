import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../core/auth/auth_controller.dart';
import '../core/scanner/scan_screen.dart';
import '../features/adjustment/adjustment_screen.dart';
import '../features/adjustment/queue_screen.dart';
import '../features/home/home_screen.dart';
import '../features/login/login_screen.dart';
import '../features/stock_lookup/stock_lookup_screen.dart';

final routerProvider = Provider<GoRouter>((ref) {
  final signedIn = ValueNotifier<bool>(ref.read(authControllerProvider).status == AuthStatus.signedIn);
  ref.listen(authControllerProvider, (_, next) => signedIn.value = next.status == AuthStatus.signedIn);
  ref.onDispose(signedIn.dispose);

  return GoRouter(
    refreshListenable: signedIn,
    redirect: (context, state) {
      final atLogin = state.matchedLocation == '/login';
      if (!signedIn.value) return atLogin ? null : '/login';
      return atLogin ? '/' : null;
    },
    routes: [
      GoRoute(path: '/login', builder: (_, _) => const LoginScreen()),
      GoRoute(path: '/', builder: (_, _) => const HomeScreen()),
      GoRoute(path: '/scan', builder: (_, _) => const ScanScreen()),
      GoRoute(path: '/lookup', builder: (_, _) => const StockLookupScreen()),
      GoRoute(
        path: '/adjust',
        builder: (_, state) => AdjustmentScreen(args: state.extra! as AdjustArgs),
      ),
      GoRoute(path: '/queue', builder: (_, _) => const QueueScreen()),
    ],
  );
});
