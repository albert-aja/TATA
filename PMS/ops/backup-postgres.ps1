param(
    [string]$BackupDir = "./backups",
    [int]$RetentionDays = 35,
    [string]$DbHost = $(if ($env:PMS_DB_HOST) { $env:PMS_DB_HOST } else { "localhost" }),
    [int]$DbPort = $(if ($env:PMS_DB_PORT) { [int]$env:PMS_DB_PORT } else { 5433 }),
    [string]$DbName = $(if ($env:PMS_DB_NAME) { $env:PMS_DB_NAME } else { "pms" }),
    [string]$DbUser = $(if ($env:PMS_DB_USER) { $env:PMS_DB_USER } else { "postgres" })
)

$ErrorActionPreference = "Stop"
New-Item -ItemType Directory -Force -Path $BackupDir | Out-Null

$stamp = (Get-Date).ToUniversalTime().ToString("yyyyMMddTHHmmssZ")
$outFile = Join-Path $BackupDir "pms-$stamp.dump"

Write-Host "Backing up $DbName ($DbHost`:$DbPort) -> $outFile"
& pg_dump --host=$DbHost --port=$DbPort --username=$DbUser --format=custom --no-owner --no-privileges --file=$outFile $DbName
if ($LASTEXITCODE -ne 0) { throw "pg_dump failed with exit code $LASTEXITCODE" }

$hash = (Get-FileHash -Algorithm SHA256 -Path $outFile).Hash.ToLowerInvariant()
"$hash  $(Split-Path -Leaf $outFile)" | Set-Content -Encoding Ascii "$outFile.sha256"

$cutoff = (Get-Date).AddDays(-$RetentionDays)
Get-ChildItem -Path $BackupDir -File | Where-Object {
    ($_.Name -like "pms-*.dump" -or $_.Name -like "pms-*.dump.sha256") -and $_.LastWriteTime -lt $cutoff
} | Remove-Item -Force

Write-Host "Backup complete: $outFile"
