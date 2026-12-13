# PMS Phase 4c — Mobile QC Inspection Flows (`pms-mobile`)

**Status:** Implemented on `main` (2026-12-13)
**Scope:** Mobile QC inspection queue, offline-buffered checklist/defect capture, photo attachment upload via `PhotoPicker`, and permission-gated inspection completion (`PASS`, `FAIL`, and `QC_OVERRIDE`-gated `CONDITIONAL`).

## Delivered Components

1. **Photo Abstraction & Models**
   - `lib/core/media/photo_picker.dart`: `PickedPhoto`, abstract `PhotoPicker`, and `DevicePhotoPicker` stub (`photoPickerProvider` overridden in widget tests with `FakePhotoPicker`).
   - `lib/core/network/models.dart`: Immutable DTO models `QcDefectCode`, `QcChecklistEntry`, `QcDefectRow`, `QcAttachmentRow`, `QcInspectionSummary`, `QcInspectionDetail`.

2. **API Client & Offline Command Queue**
   - `lib/core/network/pms_api.dart`: Added `qcDefectCodes`, `qcInspections`, `qcInspection`, `upsertQcResults`, `addQcDefect`, `completeQcInspection`, and multipart `uploadQcAttachment` (with `Idempotency-Key` support on writes).
   - `lib/core/providers.dart`: Added `photoPickerProvider` and wired `'qc.results'`, `'qc.defect'`, `'qc.attachment'` (base64-encoded bytes in durable queue payload), and `'qc.complete'` into `queueProvider`.
   - `lib/features/adjustment/queue_screen.dart`: Added human-readable labels for queued QC commands.

3. **Mobile QC Screens & Navigation**
   - `lib/features/qc/qc_inspection_list_screen.dart`: Filterable (`status`, `type`) and searchable inspection list with barcode/QR exact-match navigation via `/scan`.
   - `lib/features/qc/qc_inspection_detail_screen.dart`: Inspection header, typed checklist editor (`NUMERIC`, `PASS_FAIL`, `TEXT`), defect code logger, photo attachment capture & gallery metadata list, and inspection completion (`CONDITIONAL` gated by `QC_OVERRIDE`, `keepQuarantined` / `extendExpiresAt` options), all routed through `queueProvider`.
   - `lib/features/home/home_screen.dart` & `lib/app/router.dart`: Added `Quality inspections` entry (`QC_VIEW`) and `/qc/inspections` + `/qc/inspections/:id` routes.

4. **Tests & Verification**
   - `test/helpers.dart`: Added `qcViewer`, `qcInspector`, `qcOverrider`, `FakePhotoPicker`, and `FakeApi` QC recording methods.
   - `test/pms_api_test.dart`: Added unit tests covering QC read filters, multipart attachment upload, results, defect logging, and `Idempotency-Key` headers.
   - `test/qc_mobile_test.dart`: Added 4 widget tests covering `QC_VIEW` home gating, read-only `QC_VIEW` detail, full `QC_INSPECT` checklist + defect + photo + completion flow, and `QC_OVERRIDE` `CONDITIONAL` + offline photo queue buffering.
   - Verification (`PMS/pms-mobile`): `flutter analyze --no-pub` passed (0 issues); `flutter test --no-pub` passed (54/54 tests across unit + widget suites). Physical device testing and native `image_picker` binding are deferred.
