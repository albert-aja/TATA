import 'package:connectivity_plus/connectivity_plus.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../core/auth/auth_controller.dart';
import '../core/network/api_error.dart';
import '../core/providers.dart';
import '../core/theme/app_theme.dart';
import 'router.dart';

class PmsApp extends ConsumerStatefulWidget {
  const PmsApp({super.key, this.watchConnectivity = true});

  /// Off in tests (needs the platform plugin).
  final bool watchConnectivity;

  @override
  ConsumerState<PmsApp> createState() => _PmsAppState();
}

class _PmsAppState extends ConsumerState<PmsApp> {
  @override
  void initState() {
    super.initState();
    if (widget.watchConnectivity) {
      Connectivity().onConnectivityChanged.listen((results) async {
        if (results.every((r) => r == ConnectivityResult.none)) return;
        if (ref.read(authControllerProvider).status != AuthStatus.signedIn) return;
        try {
          await ref.read(queueProvider).drain();
        } on UnauthorizedError {
          await ref.read(authControllerProvider.notifier).onUnauthorized();
        }
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    return MaterialApp.router(
      title: 'TATA Production',
      theme: buildTheme(),
      routerConfig: ref.watch(routerProvider),
    );
  }
}
