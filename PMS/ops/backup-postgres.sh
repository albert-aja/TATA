#!/usr/bin/env bash
set -euo pipefail

# Custom-format PostgreSQL backup with SHA-256 checksum & retention pruning.
BACKUP_DIR="${BACKUP_DIR:-./backups}"
RETENTION_DAYS="${RETENTION_DAYS:-35}"
PMS_DB_HOST="${PMS_DB_HOST:-localhost}"
PMS_DB_PORT="${PMS_DB_PORT:-5433}"
PMS_DB_NAME="${PMS_DB_NAME:-pms}"
PMS_DB_USER="${PMS_DB_USER:-postgres}"

mkdir -p "$BACKUP_DIR"
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
OUT_FILE="$BACKUP_DIR/pms-$STAMP.dump"

echo "Backing up $PMS_DB_NAME ($PMS_DB_HOST:$PMS_DB_PORT) -> $OUT_FILE"
pg_dump --host="$PMS_DB_HOST" --port="$PMS_DB_PORT" --username="$PMS_DB_USER" \
  --format=custom --no-owner --no-privileges --file="$OUT_FILE" "$PMS_DB_NAME"

if command -v sha256sum >/dev/null 2>&1; then
  sha256sum "$OUT_FILE" > "$OUT_FILE.sha256"
else
  shasum -a 256 "$OUT_FILE" > "$OUT_FILE.sha256"
fi

find "$BACKUP_DIR" -type f \( -name 'pms-*.dump' -o -name 'pms-*.dump.sha256' \) -mtime +"$RETENTION_DAYS" -delete
echo "Backup complete: $OUT_FILE"
