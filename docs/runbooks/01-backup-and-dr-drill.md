# Runbook 01 — PostgreSQL Backup & Disaster Recovery Restore Drill

Reference: `docs/architecture/11-non-functional-and-security.md` §2.

## 1. Targets & Policy
- **RPO:** <= 5 minutes (continuous PostgreSQL WAL archiving + daily base backup).
- **RTO:** <= 4 hours to a working staging/recovery environment (target <= 1 hour after hardening).
- **Retention:** 14 days point-in-time recovery (PITR), 35 days daily dumps, 12 months monthly dumps.
- **Attachments:** Object/volume storage (`/var/lib/pms/attachments`) backed up daily with versioning; secrets backed up in the secret manager only (never inside DB dumps).

## 2. Running an Ad-Hoc Backup
Linux/macOS:
```bash
PMS_DB_HOST=localhost PMS_DB_PORT=5433 PMS_DB_NAME=pms PMS_DB_USER=postgres \
  ./PMS/ops/backup-postgres.sh
```
Windows (`pwsh`):
```powershell
./PMS/ops/backup-postgres.ps1 -BackupDir ./backups -RetentionDays 35
```
Verify both `<file>.dump` and `<file>.dump.sha256` are created before archiving off-host.

## 3. Quarterly (and Pre-Go-Live) Restore Drill
A successful restore drill into an isolated database is mandatory **before pilot go-live** and quarterly thereafter.

Linux/macOS:
```bash
./PMS/ops/restore-drill.sh ./backups/pms-YYYYMMDDTHHMMSSZ.dump
```
Windows (`pwsh`):
```powershell
./PMS/ops/restore-drill.ps1 -DumpFile ./backups/pms-YYYYMMDDTHHMMSSZ.dump
```

What the drill checks automatically:
1. SHA-256 integrity of the dump file.
2. Clean `pg_restore` into an isolated temporary database (`pms_restore_drill`).
3. Latest successful Flyway migration version (`public.flyway_schema_history`).
4. Zero-mismatch reconciliation between `inv.stock_ledger` (`sum(qty_delta_base)`) and `inv.stock_balance` (`qty_on_hand`).
5. Measures and prints elapsed RTO seconds, then drops `pms_restore_drill`.

After restoring staging, confirm application health via `/api/v1/ops/health-summary` (`overallStatus = HEALTHY`, `storageWritable = true`) and `/api/v1/inventory/reconcile?factoryId=...`.

## 4. Drill Log Template
| Date | Operator | Dump Checksum (prefix) | Flyway Version | Ledger Mismatches | Elapsed RTO | Outcome |
|---|---|---|---|---|---|---|
| | | | | | | |
