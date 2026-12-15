import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import '../../../core/constants/app_colors.dart';
import '../../../core/hardware/barcode_scanner_view.dart';
import '../../../core/localization/worker_locale.dart';
import '../../auth/providers/auth_provider.dart';
import '../services/inbound_receiving_service.dart';

class InboundReceiptScreen extends ConsumerStatefulWidget {
  const InboundReceiptScreen({super.key});

  @override
  ConsumerState<InboundReceiptScreen> createState() =>
      _InboundReceiptScreenState();
}

class _InboundReceiptScreenState extends ConsumerState<InboundReceiptScreen> {
  List<InboundShipmentSummaryItem> _shipments = [];
  List<IssuedPurchaseOrderItem> _purchaseOrders = [];
  bool _loading = true;
  bool _failed = false;

  @override
  void initState() {
    super.initState();
    _loadQueues();
  }

  Future<void> _loadQueues() async {
    final storeId = ref.read(authProvider).user?.storeId;
    if (storeId == null || storeId.isEmpty) {
      setState(() {
        _loading = false;
        _failed = true;
      });
      return;
    }
    setState(() {
      _loading = true;
      _failed = false;
    });
    try {
      final svc = ref.read(inboundReceivingServiceProvider);
      final results = await Future.wait([
        svc.fetchInboundShipments(storeId),
        svc.fetchIssuedPurchaseOrders(storeId),
      ]);
      if (!mounted) return;
      setState(() {
        _shipments = results[0] as List<InboundShipmentSummaryItem>;
        _purchaseOrders = results[1] as List<IssuedPurchaseOrderItem>;
        _loading = false;
      });
    } catch (_) {
      if (!mounted) return;
      setState(() {
        _loading = false;
        _failed = true;
      });
    }
  }

  Future<void> _openShipmentSheet(InboundShipmentSummaryItem summary) async {
    final svc = ref.read(inboundReceivingServiceProvider);
    try {
      final detail = await svc.fetchInboundShipmentDetail(summary.id);
      if (!mounted) return;
      await showModalBottomSheet<void>(
        context: context,
        isScrollControlled: true,
        builder: (ctx) => _InboundShipmentReceiveSheet(
          detail: detail,
          onSubmitted: () async {
            Navigator.of(ctx).pop();
            ScaffoldMessenger.of(context).showSnackBar(
              SnackBar(
                content: Text(context.l10n.inboundReceiptSubmitted),
                backgroundColor: AppColors.secondary,
              ),
            );
            await _loadQueues();
          },
        ),
      );
    } catch (_) {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(context.l10n.inboundLoadFailed),
          backgroundColor: AppColors.error,
        ),
      );
    }
  }

  Future<void> _finalizePo(IssuedPurchaseOrderItem po) async {
    final svc = ref.read(inboundReceivingServiceProvider);
    try {
      await svc.receiveAndFinalizePurchaseOrder(po);
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(context.l10n.inboundPoReceiptFinalized),
          backgroundColor: AppColors.secondary,
        ),
      );
      await _loadQueues();
    } catch (_) {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(context.l10n.inboundSubmitFailed),
          backgroundColor: AppColors.error,
        ),
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = context.l10n;
    return DefaultTabController(
      length: 2,
      child: Scaffold(
        appBar: AppBar(
          title: Text(l10n.inboundReceivingTitle),
          actions: [
            IconButton(
              icon: const Icon(Icons.refresh),
              onPressed: _loadQueues,
            ),
          ],
          bottom: TabBar(
            tabs: [
              Tab(text: '${l10n.inboundFactoryShipmentsTab} (${_shipments.length})'),
              Tab(text: '${l10n.inboundSupplierPosTab} (${_purchaseOrders.length})'),
            ],
          ),
        ),
        body: _loading
            ? const Center(child: CircularProgressIndicator())
            : _failed
            ? Center(
                child: Padding(
                  padding: const EdgeInsets.all(24),
                  child: Text(l10n.inboundLoadFailed, textAlign: TextAlign.center),
                ),
              )
            : TabBarView(
                children: [
                  _buildShipmentsList(l10n),
                  _buildPoList(l10n),
                ],
              ),
      ),
    );
  }

  Widget _buildShipmentsList(dynamic l10n) {
    if (_shipments.isEmpty) {
      return Center(
        child: Padding(
          padding: const EdgeInsets.all(24),
          child: Text(l10n.inboundNoFactoryShipments, textAlign: TextAlign.center),
        ),
      );
    }
    return ListView.separated(
      padding: const EdgeInsets.all(16),
      itemCount: _shipments.length,
      separatorBuilder: (_, _) => const SizedBox(height: 10),
      itemBuilder: (context, index) {
        final s = _shipments[index];
        return Card(
          child: ListTile(
            leading: const Icon(Icons.local_shipping_outlined),
            title: Text(
              s.externalShipmentNo,
              style: const TextStyle(fontWeight: FontWeight.w600),
            ),
            subtitle: Text(
              '${s.factoryRef ?? '-'} • ${s.status} • ${s.transferType}',
            ),
            trailing: Chip(
              label: Text(
                s.discrepancyFlag == 'NONE' ? s.status : s.discrepancyFlag,
              ),
            ),
            onTap: () => _openShipmentSheet(s),
          ),
        );
      },
    );
  }

  Widget _buildPoList(dynamic l10n) {
    if (_purchaseOrders.isEmpty) {
      return Center(
        child: Padding(
          padding: const EdgeInsets.all(24),
          child: Text(l10n.inboundNoSupplierPos, textAlign: TextAlign.center),
        ),
      );
    }
    return ListView.separated(
      padding: const EdgeInsets.all(16),
      itemCount: _purchaseOrders.length,
      separatorBuilder: (_, _) => const SizedBox(height: 10),
      itemBuilder: (context, index) {
        final po = _purchaseOrders[index];
        return Card(
          child: Padding(
            padding: const EdgeInsets.all(14),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  po.poNumber,
                  style: const TextStyle(
                    fontWeight: FontWeight.w700,
                    fontSize: 15,
                  ),
                ),
                const SizedBox(height: 4),
                Text(po.supplierName),
                const SizedBox(height: 10),
                Align(
                  alignment: Alignment.centerRight,
                  child: FilledButton.icon(
                    icon: const Icon(Icons.check_circle_outline),
                    label: Text(l10n.inboundFinalizePoReceipt),
                    onPressed: () => _finalizePo(po),
                  ),
                ),
              ],
            ),
          ),
        );
      },
    );
  }
}

class _InboundShipmentReceiveSheet extends ConsumerStatefulWidget {
  final InboundShipmentDetailData detail;
  final Future<void> Function() onSubmitted;

  const _InboundShipmentReceiveSheet({
    required this.detail,
    required this.onSubmitted,
  });

  @override
  ConsumerState<_InboundShipmentReceiveSheet> createState() =>
      _InboundShipmentReceiveSheetState();
}

class _InboundShipmentReceiveSheetState
    extends ConsumerState<_InboundShipmentReceiveSheet> {
  final Map<String, int> _receiveQty = {};
  final Map<String, int> _rejectQty = {};
  final Map<String, List<String>> _serials = {};
  bool _intercompanyAck = false;
  bool _submitting = false;

  @override
  void initState() {
    super.initState();
    _intercompanyAck = widget.detail.summary.intercompanyAcknowledged;
    for (final line in widget.detail.lines) {
      _receiveQty[line.id] = line.remainingQty;
      _rejectQty[line.id] = 0;
      _serials[line.id] = List<String>.from(line.expectedSerials);
    }
  }

  Future<void> _scanCode(InboundShipmentLineItem line) async {
    final code = await Navigator.of(context).push<String>(
      MaterialPageRoute(
        builder: (_) => BarcodeScannerModal(
          title: context.l10n.inboundScanSerial,
          prompt: line.pmsItemCode,
        ),
      ),
    );
    if (code == null || code.isEmpty || !mounted) return;
    setState(() {
      final list = _serials.putIfAbsent(line.id, () => []);
      if (!list.contains(code)) {
        list.add(code);
      }
    });
  }

  Future<void> _submit() async {
    setState(() => _submitting = true);
    try {
      final payloadLines = widget.detail.lines
          .map(
            (l) => {
              'lineId': l.id,
              'qtyReceived': _receiveQty[l.id] ?? 0,
              'qtyRejected': _rejectQty[l.id] ?? 0,
              'serialsReceived': _serials[l.id] ?? const <String>[],
            },
          )
          .where(
            (m) =>
                (m['qtyReceived'] as int) > 0 || (m['qtyRejected'] as int) > 0,
          )
          .toList();

      await ref
          .read(inboundReceivingServiceProvider)
          .receiveInboundShipment(
            widget.detail.summary.id,
            intercompanyAcknowledged: _intercompanyAck,
            lines: payloadLines,
          );
      await widget.onSubmitted();
    } catch (_) {
      if (!mounted) return;
      setState(() => _submitting = false);
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(context.l10n.inboundSubmitFailed),
          backgroundColor: AppColors.error,
        ),
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = context.l10n;
    final summary = widget.detail.summary;
    final hasUnmapped = widget.detail.lines.any(
      (l) => l.status == 'PENDING_MAPPING',
    );

    return SafeArea(
      child: Padding(
        padding: EdgeInsets.fromLTRB(
          16,
          16,
          16,
          MediaQuery.of(context).viewInsets.bottom + 16,
        ),
        child: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                summary.externalShipmentNo,
                style: const TextStyle(
                  fontSize: 18,
                  fontWeight: FontWeight.w700,
                ),
              ),
              const SizedBox(height: 8),
              if (hasUnmapped)
                Container(
                  width: double.infinity,
                  padding: const EdgeInsets.all(10),
                  margin: const EdgeInsets.only(bottom: 10),
                  decoration: BoxDecoration(
                    color: Colors.amber.withValues(alpha: 0.16),
                    borderRadius: BorderRadius.circular(8),
                  ),
                  child: Text(l10n.inboundUnmappedWarning),
                ),
              if (summary.transferType == 'INTERCOMPANY')
                CheckboxListTile(
                  contentPadding: EdgeInsets.zero,
                  value: _intercompanyAck,
                  onChanged: (v) =>
                      setState(() => _intercompanyAck = v ?? false),
                  title: Text(l10n.inboundIntercompanyAck),
                ),
              ...widget.detail.lines.map((line) {
                final rec = _receiveQty[line.id] ?? 0;
                final rej = _rejectQty[line.id] ?? 0;
                return Card(
                  margin: const EdgeInsets.symmetric(vertical: 6),
                  child: Padding(
                    padding: const EdgeInsets.all(12),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          '${line.pmsItemCode} → ${line.variantSku ?? line.status}',
                          style: const TextStyle(fontWeight: FontWeight.w600),
                        ),
                        if (line.lotNo != null || line.palletCode != null)
                          Text(
                            'Lot: ${line.lotNo ?? '-'} • Pallet: ${line.palletCode ?? '-'}',
                            style: const TextStyle(fontSize: 12),
                          ),
                        const SizedBox(height: 8),
                        Row(
                          children: [
                            Expanded(
                              child: Text('${l10n.inboundReceiveQty}: $rec'),
                            ),
                            IconButton(
                              icon: const Icon(Icons.remove_circle_outline),
                              onPressed: rec > 0
                                  ? () => setState(
                                        () => _receiveQty[line.id] = rec - 1,
                                      )
                                  : null,
                            ),
                            IconButton(
                              icon: const Icon(Icons.add_circle_outline),
                              onPressed: rec + rej < line.remainingQty
                                  ? () => setState(
                                        () => _receiveQty[line.id] = rec + 1,
                                      )
                                  : null,
                            ),
                            TextButton.icon(
                              icon: const Icon(Icons.qr_code_scanner, size: 18),
                              label: Text(l10n.inboundScanSerial),
                              onPressed: () => _scanCode(line),
                            ),
                          ],
                        ),
                      ],
                    ),
                  ),
                );
              }),
              const SizedBox(height: 12),
              SizedBox(
                width: double.infinity,
                child: FilledButton(
                  onPressed: _submitting ? null : _submit,
                  child: Text(l10n.inboundConfirmReceipt),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
