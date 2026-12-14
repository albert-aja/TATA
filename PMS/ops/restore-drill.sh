#!/usr/bin/env bash
set -euo pipefail

# Restores a backup dump into an isolated database, verifies Flyway history & stock ledger/balance reconciliation,
# reports RTO seconds, and drops the temporary database.
DUMP_FILE="${1:?Usage: $0 <path-to-pms.dump>}"
PMS_DB_HOST="${PMS_DB_HOST:-localhost}"
PMS_DB_PORT="${PMS_DB_PORT:-5433}"
PMS_DB_USER="${PMS_DB_USER:-postgres}"
DRILL_DB="${DRILL_DB:-pms_restore_drill}"

START_SEC="$(date +%s)"

if [[ -f "$DUMP_FILE.sha256" ]]; then
  (cd "$(dirname "$DUMP_FILE")" && sha256sum -c "$(basename "$DUMP_FILE").sha256")
fi

cleanup() {
  psql --host="$PMS_DB_HOST" --port="$PMS_DB_PORT" --username="$PMS_DB_USER" --dbname=postgres \
    -v ON_ERROR_STOP=1 -c "drop database if exists $DRILL_DB;" >/dev/null || true
}
trap cleanup EXIT

psql --host="$PMS_DB_HOST" --port="$PMS_DB_PORT" --username="$PMS_DB_USER" --dbname=postgres -v ON_ERROR_STOP=1 \
  -c "drop database if exists $DRILL_DB; create database $DRILL_DB;"

pg_restore --host="$PMS_DB_HOST" --port="$PMS_DB_PORT" --username="$PMS_DB_USER" \
  --dbname="$DRILL_DB" --no-owner --no-privileges "$DUMP_FILE"

FLYWAY_VER="$(psql --host="$PMS_DB_HOST" --port="$PMS_DB_PORT" --username="$PMS_DB_USER" --dbname="$DRILL_DB" -tAc \
  "select coalesce(max(version), 'none') from public.flyway_schema_history where success = true;")"

MISMATCHES="$(psql --host="$PMS_DB_HOST" --port="$PMS_DB_PORT" --username="$PMS_DB_USER" --dbname="$DRILL_DB" -tAc "
with l as (
    select factory_id, warehouse_id, coalesce(bin_id, '00000000-0000-0000-0000-000000000000'::uuid) bin_key,
           item_id, coalesce(lot_id, '00000000-0000-0000-0000-000000000000'::uuid) lot_key,
           inventory_class, sum(qty_delta_base) q
      from inv.stock_ledger
     group by 1, 2, 3, 4, 5, 6
),
b as (
    select factory_id, warehouse_id, bin_key, item_id, lot_key, inventory_class, qty_on_hand q
      from inv.stock_balance
)
select count(*)
  from l full join b
    on l.factory_id = b.factory_id and l.warehouse_id = b.warehouse_id and l.bin_key = b.bin_key
   and l.item_id = b.item_id and l.lot_key = b.lot_key and l.inventory_class = b.inventory_class
 where coalesce(l.q, 0) <> coalesce(b.q, 0);")"

ELAPSED="$(( $(date +%s) - START_SEC ))"
echo "Flyway max version: $FLYWAY_VER | Ledger/balance mismatches: $MISMATCHES | Elapsed RTO: ${ELAPSED}s"
if [[ "$MISMATCHES" != "0" ]]; then
  echo "ERROR: Ledger/balance reconciliation failed ($MISMATCHES mismatches)" >&2
  exit 1
fi
echo "Restore drill PASSED."
