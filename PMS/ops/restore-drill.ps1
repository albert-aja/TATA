param(
    [Parameter(Mandatory = $true)][string]$DumpFile,
    [string]$DbHost = $(if ($env:PMS_DB_HOST) { $env:PMS_DB_HOST } else { "localhost" }),
    [int]$DbPort = $(if ($env:PMS_DB_PORT) { [int]$env:PMS_DB_PORT } else { 5433 }),
    [string]$DbUser = $(if ($env:PMS_DB_USER) { $env:PMS_DB_USER } else { "postgres" }),
    [string]$DrillDb = "pms_restore_drill"
)

$ErrorActionPreference = "Stop"
$sw = [System.Diagnostics.Stopwatch]::StartNew()

$shaFile = "$DumpFile.sha256"
if (Test-Path $shaFile) {
    $expected = ((Get-Content $shaFile -TotalCount 1).Split()[0]).Trim().ToLowerInvariant()
    $actual = (Get-FileHash -Algorithm SHA256 -Path $DumpFile).Hash.ToLowerInvariant()
    if ($expected -ne $actual) {
        throw "SHA-256 mismatch for $DumpFile (expected $expected, got $actual)"
    }
}

try {
    & psql --host=$DbHost --port=$DbPort --username=$DbUser --dbname=postgres -v ON_ERROR_STOP=1 -c "drop database if exists $DrillDb; create database $DrillDb;"
    if ($LASTEXITCODE -ne 0) { throw "Failed creating drill DB $DrillDb" }

    & pg_restore --host=$DbHost --port=$DbPort --username=$DbUser --dbname=$DrillDb --no-owner --no-privileges $DumpFile
    if ($LASTEXITCODE -ne 0) { throw "pg_restore failed with exit code $LASTEXITCODE" }

    $flywayVer = (& psql --host=$DbHost --port=$DbPort --username=$DbUser --dbname=$DrillDb -tAc "select coalesce(max(version), 'none') from public.flyway_schema_history where success = true;").Trim()
    $reconcileSql = @"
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
 where coalesce(l.q, 0) <> coalesce(b.q, 0);
"@
    $mismatches = (& psql --host=$DbHost --port=$DbPort --username=$DbUser --dbname=$DrillDb -tAc $reconcileSql).Trim()
    $sw.Stop()
    Write-Host "Flyway max version: $flywayVer | Ledger/balance mismatches: $mismatches | Elapsed RTO: $([math]::Round($sw.Elapsed.TotalSeconds, 1))s"
    if ($mismatches -ne "0") {
        throw "Ledger/balance reconciliation failed ($mismatches mismatches)"
    }
    Write-Host "Restore drill PASSED."
} finally {
    & psql --host=$DbHost --port=$DbPort --username=$DbUser --dbname=postgres -c "drop database if exists $DrillDb;" | Out-Null
}
