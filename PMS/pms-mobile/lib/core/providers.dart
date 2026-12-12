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
      case 'wo.start':
        return api.startWorkOrder(c.payload['woId'] as String, commandId: c.commandId);
      case 'wo.complete':
        return api.completeWorkOrder(c.payload['woId'] as String, commandId: c.commandId);
      case 'wo.consume':
        return api.consumeWorkOrder(
          c.payload['woId'] as String,
          Map<String, dynamic>.from(c.payload['body'] as Map),
          commandId: c.commandId,
        );
      case 'wo.scrap':
        return api.scrapWorkOrder(
          c.payload['woId'] as String,
          Map<String, dynamic>.from(c.payload['body'] as Map),
          commandId: c.commandId,
        );
      case 'wo.output':
        return api.outputWorkOrder(
          c.payload['woId'] as String,
          Map<String, dynamic>.from(c.payload['body'] as Map),
          commandId: c.commandId,
        );
      case 'wo.defect':
        return api.recordDefect(
          c.payload['woId'] as String,
          Map<String, dynamic>.from(c.payload['body'] as Map),
          commandId: c.commandId,
        );
      case 'downtime.start':
        return api.startDowntime(
          Map<String, dynamic>.from(c.payload['body'] as Map),
          commandId: c.commandId,
        );
      case 'downtime.stop':
        return api.stopDowntime(
          c.payload['eventId'] as String,
          Map<String, dynamic>.from((c.payload['body'] as Map?) ?? const {}),
          commandId: c.commandId,
        );
      default:
        throw BusinessError(400, 'Unknown command type ${c.type}');
    }
  });
});
