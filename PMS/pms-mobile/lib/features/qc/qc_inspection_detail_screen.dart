import 'dart:convert';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/auth/auth_controller.dart';
import '../../core/media/photo_picker.dart';
import '../../core/network/api_error.dart';
import '../../core/network/models.dart';
import '../../core/offline/command.dart';
import '../../core/providers.dart';

class QcInspectionDetailScreen extends ConsumerStatefulWidget {
  const QcInspectionDetailScreen({super.key, required this.inspectionId});

  final String inspectionId;

  @override
  ConsumerState<QcInspectionDetailScreen> createState() => _QcInspectionDetailScreenState();
}

class _QcInspectionDetailScreenState extends ConsumerState<QcInspectionDetailScreen> {
  QcInspectionDetail? _detail;
  List<QcDefectCode> _defectCodes = const [];
  final Map<String, TextEditingController> _valueControllers = {};
  final Map<String, TextEditingController> _noteControllers = {};
  final Map<String, String> _resultDrafts = {};

  String? _selectedDefectCodeId;
  final _defectQty = TextEditingController(text: '1');
  String _defectSeverity = 'MINOR';
  final _defectNote = TextEditingController();

  String _outcome = 'PASS';
  final _decisionNote = TextEditingController();
  bool _keepQuarantined = true;
  final _extendExpiresAt = TextEditingController();

  bool _busy = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void dispose() {
    for (final c in _valueControllers.values) {
      c.dispose();
    }
    for (final c in _noteControllers.values) {
      c.dispose();
    }
    _defectQty.dispose();
    _defectNote.dispose();
    _decisionNote.dispose();
    _extendExpiresAt.dispose();
    super.dispose();
  }

  void _syncDrafts(QcInspectionDetail detail) {
    final sorted = [...detail.checklist]..sort((a, b) => a.seq.compareTo(b.seq));
    for (final entry in sorted) {
      final vc = _valueControllers.putIfAbsent(entry.checklistItemId, TextEditingController.new);
      if (entry.checkType == 'NUMERIC') {
        vc.text = entry.valueNumeric?.toString() ?? entry.valueText ?? '';
      } else {
        vc.text = entry.valueText ?? '';
      }
      final nc = _noteControllers.putIfAbsent(entry.checklistItemId, TextEditingController.new);
      nc.text = entry.note ?? '';
      _resultDrafts[entry.checklistItemId] = entry.result ?? (entry.checkType == 'PASS_FAIL' ? 'PASS' : 'PASS');
    }
  }

  Future<void> _load() async {
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final api = ref.read(apiProvider);
      final detail = await api.qcInspection(widget.inspectionId);
      List<QcDefectCode> codes = _defectCodes;
      if (codes.isEmpty && !detail.isTerminal) {
        try {
          codes = await api.qcDefectCodes(active: true);
        } catch (_) {
          // View-only sessions without defect catalog access can still inspect header/results.
        }
      }
      if (!mounted) return;
      _syncDrafts(detail);
      setState(() {
        _detail = detail;
        _defectCodes = codes;
        _selectedDefectCodeId ??= codes.isNotEmpty ? codes.first.id : null;
        if (codes.isNotEmpty && _selectedDefectCodeId != null) {
          final match = codes.where((c) => c.id == _selectedDefectCodeId).firstOrNull;
          if (match != null) _defectSeverity = match.defaultSeverity;
        }
      });
    } catch (e) {
      final err = ApiError.from(e);
      if (err is UnauthorizedError) {
        await ref.read(authControllerProvider.notifier).onUnauthorized();
        return;
      }
      if (mounted) setState(() => _error = err.message);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _enqueueAndDrain(
    String type,
    Map<String, dynamic> payload, {
    required String onlineMessage,
    required String offlineMessage,
  }) async {
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final q = ref.read(queueProvider);
      final cmd = await q.enqueue(type, payload);
      await q.drain();
      if (!mounted) return;
      final latest = (await ref.read(commandStoreProvider).all())
          .where((c) => c.commandId == cmd.commandId)
          .firstOrNull;
      if (!mounted) return;
      if (latest?.status == CommandStatus.rejected) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Rejected: ${latest?.error ?? 'check input'}')),
        );
      } else if (latest?.status == CommandStatus.pending || latest?.status == CommandStatus.sending) {
        ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(offlineMessage)));
      } else {
        ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(onlineMessage)));
        await _load();
      }
    } catch (e) {
      if (mounted) setState(() => _error = ApiError.from(e).message);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _saveChecklist() async {
    final detail = _detail;
    if (detail == null) return;
    final items = [...detail.checklist]..sort((a, b) => a.seq.compareTo(b.seq));
    final results = <Map<String, dynamic>>[];
    for (final entry in items) {
      final rawVal = _valueControllers[entry.checklistItemId]?.text.trim() ?? '';
      final note = _noteControllers[entry.checklistItemId]?.text.trim() ?? '';
      final result = _resultDrafts[entry.checklistItemId];
      if (entry.checkType == 'NUMERIC') {
        final parsed = rawVal.isEmpty ? null : double.tryParse(rawVal);
        if (rawVal.isNotEmpty && parsed == null) {
          setState(() => _error = 'Invalid numeric value for item ${entry.seq}');
          return;
        }
        results.add({
          'checklistItemId': entry.checklistItemId,
          'valueNumeric': ?parsed,
          'result': ?result,
          if (note.isNotEmpty) 'note': note,
        });
      } else if (entry.checkType == 'PASS_FAIL') {
        results.add({
          'checklistItemId': entry.checklistItemId,
          'result': result ?? 'PASS',
          if (note.isNotEmpty) 'note': note,
        });
      } else {
        results.add({
          'checklistItemId': entry.checklistItemId,
          if (rawVal.isNotEmpty) 'valueText': rawVal,
          'result': ?result,
          if (note.isNotEmpty) 'note': note,
        });
      }
    }
    await _enqueueAndDrain(
      'qc.results',
      {
        'inspectionId': detail.id,
        'inspectionNo': detail.no,
        'results': results,
      },
      onlineMessage: 'Checklist results saved',
      offlineMessage: 'Offline: checklist results queued',
    );
  }

  Future<void> _logDefect() async {
    final detail = _detail;
    if (detail == null || _selectedDefectCodeId == null) return;
    final qty = int.tryParse(_defectQty.text.trim());
    if (qty == null || qty <= 0) {
      setState(() => _error = 'Defect qty must be a positive integer');
      return;
    }
    final note = _defectNote.text.trim();
    await _enqueueAndDrain(
      'qc.defect',
      {
        'inspectionId': detail.id,
        'inspectionNo': detail.no,
        'body': {
          'defectCodeId': _selectedDefectCodeId,
          'qty': qty,
          'severity': _defectSeverity,
          if (note.isNotEmpty) 'note': note,
        },
      },
      onlineMessage: 'Defect logged',
      offlineMessage: 'Offline: defect queued',
    );
    if (mounted && _error == null) _defectNote.clear();
  }

  Future<void> _attachPhoto({PhotoSource source = PhotoSource.camera}) async {
    final detail = _detail;
    if (detail == null) return;
    final PickedPhoto? photo;
    try {
      photo = await ref.read(photoPickerProvider).pickPhoto(source: source);
    } on PhotoCaptureException catch (e) {
      if (!mounted) return;
      setState(() => _error = e.message);
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(e.message)));
      return;
    }
    if (photo == null || !mounted) return;
    await _enqueueAndDrain(
      'qc.attachment',
      {
        'inspectionId': detail.id,
        'inspectionNo': detail.no,
        'fileName': photo.fileName,
        'contentType': photo.contentType,
        'bytesBase64': base64Encode(photo.bytes),
      },
      onlineMessage: 'Photo attached: ${photo.fileName}',
      offlineMessage: 'Offline: photo ${photo.fileName} queued',
    );
  }

  Future<void> _complete() async {
    final detail = _detail;
    if (detail == null) return;
    final note = _decisionNote.text.trim();
    final extend = _extendExpiresAt.text.trim();
    if (_outcome == 'CONDITIONAL' && note.isEmpty) {
      setState(() => _error = 'Conditional outcome requires a decision note');
      return;
    }
    await _enqueueAndDrain(
      'qc.complete',
      {
        'inspectionId': detail.id,
        'inspectionNo': detail.no,
        'body': {
          'outcome': _outcome,
          if (note.isNotEmpty) 'decisionNote': note,
          if (_outcome == 'FAIL' && detail.inspectionType == 'INCOMING') 'keepQuarantined': _keepQuarantined,
          if (_outcome != 'FAIL' && extend.isNotEmpty) 'extendExpiresAt': extend,
        },
      },
      onlineMessage: 'Inspection completed ($_outcome)',
      offlineMessage: 'Offline: completion queued',
    );
  }

  @override
  Widget build(BuildContext context) {
    final me = ref.watch(authControllerProvider).me;
    final canInspect = me?.can('QC_INSPECT') ?? false;
    final canOverride = me?.can('QC_OVERRIDE') ?? false;
    final detail = _detail;
    final editable = canInspect && detail != null && !detail.isTerminal;

    return Scaffold(
      appBar: AppBar(
        title: Text(detail?.no ?? 'Quality inspection'),
        actions: [
          IconButton(tooltip: 'Refresh', icon: const Icon(Icons.refresh), onPressed: _busy ? null : _load),
        ],
      ),
      body: detail == null
          ? Center(
              child: _busy
                  ? const CircularProgressIndicator()
                  : Padding(
                      padding: const EdgeInsets.all(16),
                      child: Text(_error ?? 'Not found'),
                    ),
            )
          : SingleChildScrollView(
              padding: const EdgeInsets.all(16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                if (_busy) const LinearProgressIndicator(),
                if (_error != null)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 12),
                    child: Text(_error!, style: TextStyle(color: Theme.of(context).colorScheme.error)),
                  ),
                Card(
                  child: Padding(
                    padding: const EdgeInsets.all(16),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          '${detail.inspectionType} · ${detail.status}',
                          style: Theme.of(context).textTheme.titleMedium,
                        ),
                        const SizedBox(height: 6),
                        if (detail.itemCode != null) Text('Item: ${detail.itemCode} — ${detail.itemName ?? ''}'),
                        Text('Sample qty: ${detail.sampleQty} ${detail.uom ?? ''}'),
                        if (detail.lotNo != null)
                          Text('Lot: ${detail.lotNo} (${detail.lotStatus ?? '-'})'
                              '${detail.lotExpiresAt != null ? ' · Exp ${detail.lotExpiresAt}' : ''}'),
                        if (detail.planCode != null)
                          Text('Plan: ${detail.planCode} v${detail.planVersion ?? 1}'),
                        if (detail.decisionNote != null && detail.decisionNote!.isNotEmpty)
                          Padding(
                            padding: const EdgeInsets.only(top: 6),
                            child: Text('Decision note: ${detail.decisionNote}'),
                          ),
                      ],
                    ),
                  ),
                ),
                const SizedBox(height: 16),
                Text('Checklist', style: Theme.of(context).textTheme.titleMedium),
                const SizedBox(height: 8),
                if (detail.checklist.isEmpty)
                  const Text('No checklist items attached to this inspection.')
                else ...[
                  for (final entry in ([...detail.checklist]..sort((a, b) => a.seq.compareTo(b.seq))))
                    Card(
                      child: Padding(
                        padding: const EdgeInsets.all(12),
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              '${entry.seq}. ${entry.description}'
                              '${entry.critical ? ' [CRITICAL]' : ''}'
                              '${entry.required ? ' *' : ''}',
                              style: Theme.of(context).textTheme.titleSmall,
                            ),
                            if (entry.specMin != null || entry.specMax != null)
                              Text(
                                'Spec: ${entry.specMin ?? '-'} .. ${entry.specMax ?? '-'} ${entry.uom ?? ''}',
                                style: Theme.of(context).textTheme.bodySmall,
                              ),
                            const SizedBox(height: 8),
                            if (entry.checkType != 'PASS_FAIL') ...[
                              TextField(
                                key: Key('qc_value_${entry.checklistItemId}'),
                                controller: _valueControllers[entry.checklistItemId],
                                enabled: editable,
                                keyboardType: entry.checkType == 'NUMERIC'
                                    ? const TextInputType.numberWithOptions(decimal: true)
                                    : TextInputType.text,
                                decoration: InputDecoration(
                                  labelText: entry.checkType == 'NUMERIC'
                                      ? 'Measured value (${entry.uom ?? 'num'})'
                                      : 'Observed value',
                                ),
                              ),
                              const SizedBox(height: 8),
                            ],
                            DropdownButtonFormField<String>(
                              key: Key('qc_result_${entry.checklistItemId}'),
                              initialValue: _resultDrafts[entry.checklistItemId] ?? 'PASS',
                              decoration: const InputDecoration(labelText: 'Check result'),
                              items: const [
                                DropdownMenuItem(value: 'PASS', child: Text('PASS')),
                                DropdownMenuItem(value: 'FAIL', child: Text('FAIL')),
                                DropdownMenuItem(value: 'NA', child: Text('N/A')),
                              ],
                              onChanged: editable
                                  ? (v) => setState(() => _resultDrafts[entry.checklistItemId] = v ?? 'PASS')
                                  : null,
                            ),
                            const SizedBox(height: 8),
                            TextField(
                              key: Key('qc_note_${entry.checklistItemId}'),
                              controller: _noteControllers[entry.checklistItemId],
                              enabled: editable,
                              decoration: const InputDecoration(labelText: 'Item note (optional)'),
                            ),
                          ],
                        ),
                      ),
                    ),
                  if (editable)
                    Padding(
                      padding: const EdgeInsets.only(top: 8),
                      child: FilledButton(
                        onPressed: _busy ? null : _saveChecklist,
                        child: const Text('Save checklist'),
                      ),
                    ),
                ],
                const SizedBox(height: 20),
                Text('Defects (${detail.defects.length})', style: Theme.of(context).textTheme.titleMedium),
                const SizedBox(height: 8),
                if (detail.defects.isEmpty)
                  const Text('No defects logged.')
                else
                  for (final d in detail.defects)
                    Card(
                      child: ListTile(
                        title: Text('${d.defectCode} — ${d.defectName}'),
                        subtitle: Text('Qty: ${d.qty} · ${d.severity}${d.note != null ? ' · ${d.note}' : ''}'),
                      ),
                    ),
                if (editable && _defectCodes.isNotEmpty) ...[
                  const SizedBox(height: 8),
                  Card(
                    child: Padding(
                      padding: const EdgeInsets.all(12),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.stretch,
                        children: [
                          DropdownButtonFormField<String>(
                            key: const Key('qc_defect_code'),
                            initialValue: _selectedDefectCodeId,
                            decoration: const InputDecoration(labelText: 'Defect code'),
                            items: _defectCodes
                                .map((c) => DropdownMenuItem(value: c.id, child: Text('${c.code} — ${c.name}')))
                                .toList(),
                            onChanged: (v) {
                              final match = _defectCodes.where((c) => c.id == v).firstOrNull;
                              setState(() {
                                _selectedDefectCodeId = v;
                                if (match != null) _defectSeverity = match.defaultSeverity;
                              });
                            },
                          ),
                          const SizedBox(height: 8),
                          Row(children: [
                            Expanded(
                              child: TextField(
                                key: const Key('qc_defect_qty'),
                                controller: _defectQty,
                                keyboardType: TextInputType.number,
                                decoration: const InputDecoration(labelText: 'Defect qty'),
                              ),
                            ),
                            const SizedBox(width: 12),
                            Expanded(
                              child: DropdownButtonFormField<String>(
                                key: const Key('qc_defect_severity'),
                                initialValue: _defectSeverity,
                                decoration: const InputDecoration(labelText: 'Severity'),
                                items: const [
                                  DropdownMenuItem(value: 'MINOR', child: Text('MINOR')),
                                  DropdownMenuItem(value: 'MAJOR', child: Text('MAJOR')),
                                  DropdownMenuItem(value: 'CRITICAL', child: Text('CRITICAL')),
                                ],
                                onChanged: (v) => setState(() => _defectSeverity = v ?? 'MINOR'),
                              ),
                            ),
                          ]),
                          const SizedBox(height: 8),
                          TextField(
                            key: const Key('qc_defect_note'),
                            controller: _defectNote,
                            decoration: const InputDecoration(labelText: 'Defect note (optional)'),
                          ),
                          const SizedBox(height: 12),
                          OutlinedButton(
                            onPressed: _busy ? null : _logDefect,
                            child: const Text('Log defect'),
                          ),
                        ],
                      ),
                    ),
                  ),
                ],
                const SizedBox(height: 20),
                Text('Photos (${detail.attachments.length})', style: Theme.of(context).textTheme.titleMedium),
                const SizedBox(height: 8),
                if (detail.attachments.isEmpty)
                  const Text('No photos uploaded.')
                else
                  for (final att in detail.attachments)
                    Card(
                      child: ListTile(
                        leading: const Icon(Icons.photo_outlined),
                        title: Text(att.fileName),
                        subtitle: Text('${att.contentType} · ${att.sizeBytes} B'),
                      ),
                    ),
                if (editable)
                  Padding(
                    padding: const EdgeInsets.only(top: 8),
                    child: Row(
                      children: [
                        Expanded(
                          child: OutlinedButton.icon(
                            onPressed: _busy ? null : () => _attachPhoto(source: PhotoSource.camera),
                            icon: const Icon(Icons.photo_camera),
                            label: const Text('Attach photo'),
                          ),
                        ),
                        const SizedBox(width: 8),
                        Expanded(
                          child: OutlinedButton.icon(
                            onPressed: _busy ? null : () => _attachPhoto(source: PhotoSource.gallery),
                            icon: const Icon(Icons.photo_library_outlined),
                            label: const Text('From gallery'),
                          ),
                        ),
                      ],
                    ),
                  ),
                if (editable) ...[
                  const SizedBox(height: 24),
                  Text('Complete inspection', style: Theme.of(context).textTheme.titleMedium),
                  const SizedBox(height: 8),
                  Card(
                    child: Padding(
                      padding: const EdgeInsets.all(12),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.stretch,
                        children: [
                          DropdownButtonFormField<String>(
                            key: const Key('qc_outcome'),
                            initialValue: _outcome,
                            decoration: const InputDecoration(labelText: 'Outcome'),
                            items: [
                              const DropdownMenuItem(value: 'PASS', child: Text('PASS')),
                              const DropdownMenuItem(value: 'FAIL', child: Text('FAIL')),
                              if (canOverride)
                                const DropdownMenuItem(value: 'CONDITIONAL', child: Text('CONDITIONAL')),
                            ],
                            onChanged: (v) => setState(() => _outcome = v ?? 'PASS'),
                          ),
                          const SizedBox(height: 8),
                          TextField(
                            key: const Key('qc_decision_note'),
                            controller: _decisionNote,
                            decoration: const InputDecoration(labelText: 'Decision note'),
                          ),
                          if (_outcome == 'FAIL' && detail.inspectionType == 'INCOMING')
                            SwitchListTile(
                              contentPadding: EdgeInsets.zero,
                              title: const Text('Keep lot quarantined'),
                              value: _keepQuarantined,
                              onChanged: (v) => setState(() => _keepQuarantined = v),
                            ),
                          if (_outcome != 'FAIL' && detail.lotId != null) ...[
                            const SizedBox(height: 8),
                            TextField(
                              key: const Key('qc_extend_expiry'),
                              controller: _extendExpiresAt,
                              decoration: const InputDecoration(labelText: 'Extend lot expiry (YYYY-MM-DD, optional)'),
                            ),
                          ],
                          const SizedBox(height: 12),
                          FilledButton(
                            onPressed: _busy ? null : _complete,
                            child: const Text('Complete inspection'),
                          ),
                        ],
                      ),
                    ),
                  ),
                ],
              ],
            ),
          ),
    );
  }
}
