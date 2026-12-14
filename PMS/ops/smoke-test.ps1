param(
    [string]$BaseUrl = $(if ($env:PMS_BASE_URL) { $env:PMS_BASE_URL } else { "http://localhost:8081" }),
    [string]$WebOrigin = $(if ($env:PMS_WEB_ORIGIN) { $env:PMS_WEB_ORIGIN } else { "http://localhost:5174" }),
    [string]$Token = $env:PMS_TOKEN
)

$ErrorActionPreference = "Stop"

Write-Host "Checking liveness & readiness on $BaseUrl..."
$live = Invoke-RestMethod -Uri "$BaseUrl/actuator/health/liveness"
if ($live.status -ne "UP") { throw "Liveness check returned $($live.status)" }

$cid = "smoke-" + [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
$readyResp = Invoke-WebRequest -Uri "$BaseUrl/actuator/health/readiness" -Headers @{ "X-Correlation-Id" = $cid } -UseBasicParsing
$readyJson = $readyResp.Content | ConvertFrom-Json
if ($readyJson.status -ne "UP") { throw "Readiness check returned $($readyJson.status)" }
if ($readyResp.Headers["X-Correlation-Id"] -ne $cid) { throw "Missing or mismatched X-Correlation-Id response header" }

Write-Host "Checking CORS preflight for Idempotency-Key & X-Correlation-Id..."
$preflight = Invoke-WebRequest -Method Options -Uri "$BaseUrl/api/v1/shipments" -Headers @{
    "Origin" = $WebOrigin
    "Access-Control-Request-Method" = "POST"
    "Access-Control-Request-Headers" = "authorization,content-type,idempotency-key,x-correlation-id"
} -UseBasicParsing
if ($preflight.Headers["Access-Control-Allow-Origin"] -ne $WebOrigin) {
    throw "CORS preflight did not grant $WebOrigin"
}

if ($Token) {
    Write-Host "Checking /api/v1/ops/health-summary..."
    $ops = Invoke-RestMethod -Uri "$BaseUrl/api/v1/ops/health-summary" -Headers @{ "Authorization" = "Bearer $Token" }
    Write-Host "Ops overallStatus: $($ops.overallStatus)"
}

Write-Host "Smoke tests PASSED."
