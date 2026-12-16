import 'dart:io';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:path/path.dart' as p;
import 'package:path_provider/path_provider.dart';
import 'package:supabase_flutter/supabase_flutter.dart';

import 'app/app.dart';
import 'core/auth/auth_gateway.dart';
import 'core/config/app_config.dart';
import 'core/offline/encrypted_command_store.dart';
import 'core/providers.dart';
import 'core/theme/app_theme.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();

  if (AppConfig.supabaseUrl.isEmpty || AppConfig.supabaseAnonKey.isEmpty) {
    runApp(MaterialApp(
      theme: buildTheme(),
      home: const Scaffold(
        body: Center(
          child: Padding(
            padding: EdgeInsets.all(24),
            child: Text('Missing config. Run with --dart-define=SUPABASE_URL=... --dart-define=SUPABASE_ANON_KEY=...'),
          ),
        ),
      ),
    ));
    return;
  }

  await Supabase.initialize(url: AppConfig.supabaseUrl, publishableKey: AppConfig.supabaseAnonKey);
  final dir = await getApplicationSupportDirectory();
  final store = EncryptedCommandStore(
    File(p.join(dir.path, 'command_queue.enc')),
    SecureQueueKeyStore(),
    legacyPlaintextFile: File(p.join(dir.path, 'command_queue.json')),
  );

  final container = ProviderContainer(overrides: [
    authGatewayProvider.overrideWithValue(SupabaseAuthGateway()),
    commandStoreProvider.overrideWithValue(store),
  ]);
  await container.read(queueProvider).init();

  runApp(UncontrolledProviderScope(container: container, child: const PmsApp()));
}
