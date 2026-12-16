import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:pms_mobile/core/media/photo_picker.dart';
import 'package:pms_mobile/core/network/api_error.dart';
import 'package:pms_mobile/core/network/models.dart';

import 'helpers.dart';

QcInspectionDetail _sampleDetail({String status = 'PENDING'}) => QcInspectionDetail(
      id: 'qci-1',
      no: 'QCI-202612-0001',
      factoryId: 'fa',
      planCode: 'IN-STEEL',
      planVersion: 1,
      inspectionType: 'INCOMING',
      subjectType: 'GOODS_RECEIPT_LINE',
      subjectId: 'grl-1',
      itemId: 'item-1',
      itemCode: 'RM-STEEL',
      itemName: 'Steel Coil',
      lotId: 'lot-1',
      lotNo: 'LOT-001',
      lotStatus: 'QUARANTINE',
      sampleQty: 5,
      uom: 'KG',
      status: status,
      startedAt: '2026-12-13T08:00:00Z',
      checklist: const [
        QcChecklistEntry(
          checklistItemId: 'ci-1',
          seq: 1,
          description: 'Thickness gauge',
          checkType: 'NUMERIC',
          specMin: 1.0,
          specMax: 1.5,
          uom: 'MM',
          critical: true,
          required: true,
        ),
        QcChecklistEntry(
          checklistItemId: 'ci-2',
          seq: 2,
          description: 'Surface finish ok',
          checkType: 'PASS_FAIL',
          critical: false,
          required: true,
        ),
      ],
    );

FakeApi _qcApi({String status = 'PENDING', Object? failFirstWriteWith}) => FakeApi(
      failFirstWriteWith: failFirstWriteWith,
      qcDefectCodeRows: const [
        QcDefectCode(id: 'dc-1', code: 'SCRATCH', name: 'Surface Scratch', defaultSeverity: 'MAJOR', active: true),
      ],
      qcInspectionRows: [
        QcInspectionSummary(
          id: 'qci-1',
          no: 'QCI-202612-0001',
          factoryId: 'fa',
          inspectionType: 'INCOMING',
          subjectType: 'GOODS_RECEIPT_LINE',
          subjectId: 'grl-1',
          itemCode: 'RM-STEEL',
          itemName: 'Steel Coil',
          lotId: 'lot-1',
          lotNo: 'LOT-001',
          status: status,
          startedAt: '2026-12-13T08:00:00Z',
        ),
      ],
      qcInspectionDetail: _sampleDetail(status: status),
    );

void main() {
  testWidgets('Home gates Quality inspections on QC_VIEW', (tester) async {
    await pumpApp(tester, api: _qcApi(), signedInAs: staff);
    expect(find.text('Quality inspections'), findsNothing);

    await pumpApp(tester, api: _qcApi(), signedInAs: qcViewer);
    expect(find.text('Quality inspections'), findsOneWidget);
  });

  testWidgets('QC viewer sees read-only detail without inspection action buttons', (tester) async {
    await pumpApp(tester, api: _qcApi(), signedInAs: qcViewer);
    await tester.tap(find.text('Quality inspections'));
    await tester.pumpAndSettle();

    expect(find.text('QCI-202612-0001 · INCOMING'), findsOneWidget);
    await tester.tap(find.text('QCI-202612-0001 · INCOMING'));
    await tester.pumpAndSettle();

    expect(find.text('1. Thickness gauge [CRITICAL] *'), findsOneWidget);
    expect(find.text('Save checklist'), findsNothing);
    expect(find.text('Attach photo'), findsNothing);
    expect(find.text('Complete inspection'), findsNothing);
  });

  testWidgets('Inspector captures checklist, logs defect, attaches photo, and completes inspection', (tester) async {
    final api = _qcApi();
    final picker = FakePhotoPicker(
      PickedPhoto(
        fileName: 'coil-damage.jpg',
        contentType: 'image/jpeg',
        bytes: Uint8List.fromList([10, 20, 30, 40]),
      ),
    );

    await pumpApp(tester, api: api, signedInAs: qcInspector, photoPicker: picker);
    await tester.tap(find.text('Quality inspections'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('QCI-202612-0001 · INCOMING'));
    await tester.pumpAndSettle();

    // Checklist capture
    await tester.enterText(find.byKey(const Key('qc_value_ci-1')), '1.25');
    final saveBtn = find.text('Save checklist');
    await tester.ensureVisible(saveBtn);
    await tester.tap(saveBtn);
    await tester.pumpAndSettle();

    expect(api.qcCalls.where((c) => c.kind == 'results'), hasLength(1));

    // Defect logging
    final defectBtn = find.text('Log defect');
    await tester.ensureVisible(defectBtn);
    await tester.tap(defectBtn);
    await tester.pumpAndSettle();

    expect(api.qcCalls.where((c) => c.kind == 'defect'), hasLength(1));
    expect(find.text('SCRATCH — Surface Scratch'), findsWidgets);

    // Photo attachment
    final photoBtn = find.text('Attach photo');
    await tester.ensureVisible(photoBtn);
    await tester.tap(photoBtn);
    await tester.pumpAndSettle();

    final attCall = api.qcCalls.firstWhere((c) => c.kind == 'attachment');
    expect(attCall.body?['fileName'], 'coil-damage.jpg');
    expect(find.text('coil-damage.jpg'), findsWidgets);

    // CONDITIONAL should not appear for qcInspector without QC_OVERRIDE
    final outcomeField = find.byKey(const Key('qc_outcome'));
    await tester.ensureVisible(outcomeField);
    await tester.tap(outcomeField);
    await tester.pumpAndSettle();
    expect(find.text('CONDITIONAL'), findsNothing);
    await tester.tap(find.text('PASS').last);
    await tester.pumpAndSettle();

    final completeBtn = find.widgetWithText(FilledButton, 'Complete inspection');
    await tester.ensureVisible(completeBtn);
    await tester.tap(completeBtn);
    await tester.pumpAndSettle();

    final doneCall = api.qcCalls.firstWhere((c) => c.kind == 'complete');
    expect(doneCall.body?['outcome'], 'PASS');
    expect(find.text('INCOMING · PASSED'), findsOneWidget);
  });

  testWidgets('QC_OVERRIDE sees CONDITIONAL and offline photo upload queues for retry', (tester) async {
    final api = _qcApi(failFirstWriteWith: const NetworkError('Offline'));
    final picker = FakePhotoPicker(
      PickedPhoto(
        fileName: 'offline-photo.jpg',
        contentType: 'image/jpeg',
        bytes: Uint8List.fromList([1, 2, 3]),
      ),
    );

    final store = await pumpApp(tester, api: api, signedInAs: qcOverrider, photoPicker: picker);
    await tester.tap(find.text('Quality inspections'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('QCI-202612-0001 · INCOMING'));
    await tester.pumpAndSettle();

    final photoBtn = find.text('Attach photo');
    await tester.ensureVisible(photoBtn);
    await tester.tap(photoBtn);
    await tester.pumpAndSettle();

    expect(find.text('Offline: photo offline-photo.jpg queued'), findsOneWidget);
    final queued = await store.all();
    expect(queued.single.type, 'qc.attachment');
    expect(api.qcCalls, isEmpty);

    // Verify QC_OVERRIDE sees CONDITIONAL option
    final outcomeField = find.byKey(const Key('qc_outcome'));
    await tester.ensureVisible(outcomeField);
    await tester.tap(outcomeField);
    await tester.pumpAndSettle();
    expect(find.text('CONDITIONAL'), findsOneWidget);
  });

  testWidgets('From gallery picks with PhotoSource.gallery and capture errors show friendly message', (tester) async {
    final api = _qcApi();
    final galleryPicker = FakePhotoPicker(
      PickedPhoto(
        fileName: 'gallery-evidence.png',
        contentType: 'image/png',
        bytes: Uint8List.fromList([9, 8, 7]),
      ),
    );

    await pumpApp(tester, api: api, signedInAs: qcInspector, photoPicker: galleryPicker);
    await tester.tap(find.text('Quality inspections'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('QCI-202612-0001 · INCOMING'));
    await tester.pumpAndSettle();

    final galleryBtn = find.text('From gallery');
    await tester.ensureVisible(galleryBtn);
    await tester.tap(galleryBtn);
    await tester.pumpAndSettle();

    expect(galleryPicker.lastSource, PhotoSource.gallery);
    expect(api.qcCalls.where((c) => c.kind == 'attachment'), hasLength(1));

    // Surface friendly error on permission failure without enqueuing
    galleryPicker.errorToThrow = const PhotoCaptureException('Camera permission denied.');
    final camBtn = find.text('Attach photo');
    await tester.ensureVisible(camBtn);
    await tester.tap(camBtn);
    await tester.pumpAndSettle();

    expect(galleryPicker.lastSource, PhotoSource.camera);
    expect(find.text('Camera permission denied.'), findsWidgets);
    expect(api.qcCalls.where((c) => c.kind == 'attachment'), hasLength(1));
  });
}
