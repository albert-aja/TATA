import 'dart:convert';

import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'auth/auth_gateway.dart';
import 'config/app_config.dart';
import 'media/photo_picker.dart';
import 'network/api_error.dart';
import 'network/pms_api.dart';
import 'offline/command_queue.dart';
import 'offline/command_store.dart';

/// Overridden in main.dart (real) and in tests (fakes).
final authGatewayProvider = Provider<AuthGateway>((ref) => throw UnimplementedError('authGatewayProvider'));
final commandStoreProvider = Provider<CommandStore>((ref) => throw UnimplementedError('commandStoreProvider'));
final photoPickerProvider = Provider<PhotoPicker>((ref) => const DevicePhotoPicker());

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
      case 'qc.results':
        await api.upsertQcResults(
          c.payload['inspectionId'] as String,
          ((c.payload['results'] as List?) ?? const [])
              .map((e) => Map<String, dynamic>.from(e as Map))
              .toList(),
          commandId: c.commandId,
        );
        return;
      case 'qc.defect':
        await api.addQcDefect(
          c.payload['inspectionId'] as String,
          Map<String, dynamic>.from(c.payload['body'] as Map),
          commandId: c.commandId,
        );
        return;
      case 'qc.attachment':
        await api.uploadQcAttachment(
          c.payload['inspectionId'] as String,
          bytes: base64Decode(c.payload['bytesBase64'] as String),
          fileName: c.payload['fileName'] as String,
          contentType: c.payload['contentType'] as String,
          ownerType: c.payload['ownerType'] as String?,
          ownerId: c.payload['ownerId'] as String?,
          commandId: c.commandId,
        );
        return;
      case 'qc.complete':
        await api.completeQcInspection(
          c.payload['inspectionId'] as String,
          Map<String, dynamic>.from(c.payload['body'] as Map),
          commandId: c.commandId,
        );
        return;
      case 'receipt.create':
        await api.createGoodsReceipt(
          Map<String, dynamic>.from(c.payload['body'] as Map),
          commandId: c.commandId,
        );
        return;
      case 'receipt.post':
        await api.postGoodsReceipt(c.payload['receiptId'] as String, commandId: c.commandId);
        return;
      case 'putaway.create':
        await api.createPutawayTask(
          Map<String, dynamic>.from(c.payload['body'] as Map),
          commandId: c.commandId,
        );
        return;
      case 'putaway.complete':
        await api.completePutawayTask(c.payload['taskId'] as String, commandId: c.commandId);
        return;
      case 'pallet.label':
        await api.printPalletLabel(
          c.payload['palletId'] as String,
          copies: (c.payload['copies'] as num?)?.toInt() ?? 1,
          commandId: c.commandId,
        );
        return;
      case 'transfer.create':
        await api.createTransfer(
          Map<String, dynamic>.from(c.payload['body'] as Map),
          commandId: c.commandId,
        );
        return;
      case 'transfer.post':
        await api.postTransfer(c.payload['transferId'] as String, commandId: c.commandId);
        return;
      case 'count.lines':
        await api.recordStockCountLines(
          c.payload['countId'] as String,
          ((c.payload['lines'] as List?) ?? const []).map((e) => Map<String, dynamic>.from(e as Map)).toList(),
          commandId: c.commandId,
        );
        return;
      case 'count.submit':
        await api.submitStockCount(c.payload['countId'] as String);
        return;
      case 'approval.approve':
        await api.approveRequest(
          c.payload['requestId'] as String,
          note: c.payload['note'] as String?,
          commandId: c.commandId,
        );
        return;
      case 'approval.reject':
        await api.rejectRequest(
          c.payload['requestId'] as String,
          reason: c.payload['reason'] as String,
          commandId: c.commandId,
        );
        return;
      default:
        throw BusinessError(400, 'Unknown command type ${c.type}');
    }
  });
});
