import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'auth/auth_gateway.dart';
import 'config/app_config.dart';
import 'network/api_error.dart';
import 'network/pms_api.dart';
import 'offline/command_queue.dart';
import 'offline/command_store.dart';

/// Overridden in main.dart (real) and in tests (fakes).
final authGatewayProvider = Provider<AuthGateway>((ref) => throw UnimplementedError('authGatewayProvider'));
final commandStoreProvider = Provider<CommandStore>((ref) => throw UnimplementedError('commandStoreProvider'));

final apiProvider = Provider<PmsApi>((ref) => PmsApi.create(
      baseUrl: AppConfig.apiBaseUrl,
      token: () => ref.read(authGatewayProvider).accessToken(),
    ));

final queueProvider = Provider<CommandQueue>((ref) {
  final api = ref.watch(apiProvider);
  return CommandQueue(ref.watch(commandStoreProvider), (c) async {
    switch (c.type) {
      case 'adjustment.create':
        return api.createAdjustmentDraft(c.payload, commandId: c.commandId);
      default:
        throw BusinessError(400, 'Unknown command type ${c.type}');
    }
  });
});
