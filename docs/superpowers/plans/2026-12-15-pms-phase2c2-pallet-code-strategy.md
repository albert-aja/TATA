# PMS Phase 2c-2 Follow-Up (Roadmap B4c): `PalletCodeStrategy` & Required SSCC Prefix — Implementation Summary

> **Status:** Implemented on `main` (2026-12-15)  
> **Architecture references:** `docs/architecture/13-hardware-and-labels.md` (§1 Decision H-1), `docs/architecture/07-gap-review.md` (§2 G9), `docs/architecture/14-revised-roadmap.md` (§4 B4c)

---

## 1. Scope Implemented

### 1.1 Migration (`V28__pallet_code_strategy.sql`) & Schema
- Widened `inv.pallet.code` from `varchar(18)` to `varchar(30)` (matching doc 13 §1 design and keeping previously issued 18-digit SSCC codes intact).
- Widened `inv.label_print_log.format` to `varchar(20)`.
- Created sequence `inv.pallet_internal_seq`.

### 1.2 Pluggable `PalletCodeStrategy` & Removal of Hardcoded Sample GS1 Prefix
- Added `PalletCodeMode` (`INTERNAL`, `SSCC18`), `PalletCodeStrategy`, `InternalPalletCodeStrategy`, `Sscc18PalletCodeStrategy`, and `PalletCodeStrategyConfig` in `com.pms.inventory`.
- **`INTERNAL` default (`pms.pallet.code-strategy=INTERNAL`):** Generates `PAL-<FACTORY>-<yyMM>-<seq>` (`<= 30` chars, factory timezone `yyMM`, `inv.pallet_internal_seq` `%06d`). Works with empty `pms.sscc.company-prefix`.
- **`SSCC18` (`pms.pallet.code-strategy=SSCC18`):** Removed `@Value("${pms.sscc.company-prefix:0614141}")` from `Sscc.java`. Startup fails fast with `IllegalStateException` unless a valid 7..10 digit `pms.sscc.company-prefix` is explicitly configured.
- Updated `Pallet.java`, `PalletDtos.java` (`LabelRequest.format` pattern `INTERNAL|SSCC`), `PalletService.java` (`PalletService.resolveLabelFormat` defaults `"SSCC"` for existing 18-digit SSCC codes, `"INTERNAL"` for internal codes, and rejects requesting `"SSCC"` on internal pallet codes), `application.yml`, and `PMS/.env.example`.

### 1.3 Mobile & Web Alignment
- Confirmed `PMS/pms-web/src/features/pallets/api.ts` omits `format` when requesting labels (backend derives `INTERNAL` vs `SSCC`).
- Updated `PMS/pms-mobile` (`pms_api.dart`, `putaway_screen.dart`, `helpers.dart`) so `printPalletLabel` sends optional `format` rather than hardcoding `'SSCC'`, and updated pallet filter label to `'Filter pallet code'`.

### 1.4 Tests
- Added `PalletCodeStrategyUnitTest` verifying default `INTERNAL` generation without prefix, fail-fast on missing/invalid GS1 prefix under `SSCC18`, valid mod-10 SSCC generation when prefix configured, invalid strategy rejection, and `resolveLabelFormat`.
- Updated `PalletApiIT` for default `INTERNAL` pallet code assertion.

---

## 2. Verification Summary
- **PMS Backend (`PMS/pms-backend`):** `.\mvnw.cmd test "-Dtest=!*IT,!SsccTest"` -> **Tests run: 121, Failures: 0, Errors: 0, Skipped: 0 (`BUILD SUCCESS`)**; `.\mvnw.cmd test-compile` -> **301 main + 118 test files compiled cleanly** (`*IT` & `SsccTest` await Docker Desktop).
- **PMS Mobile (`PMS/pms-mobile`):** `flutter analyze --no-pub` (**0 issues**), `flutter test --no-pub` (**58/58 passed**).
