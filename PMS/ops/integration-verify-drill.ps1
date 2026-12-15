param(
    [string]$PmsBaseUrl = $(if ($env:PMS_BASE_URL) { $env:PMS_BASE_URL } else { "http://localhost:8081" }),
    [string]$SmsBaseUrl = $(if ($env:SMS_BASE_URL) { $env:SMS_BASE_URL } else { "http://localhost:8080" }),
    [string]$PartnerCode = $(if ($env:INTEG_PARTNER_CODE) { $env:INTEG_PARTNER_CODE } else { "PMS_MAIN" }),
    [string]$SmsPartnerCode = $(if ($env:INTEG_SMS_PARTNER_CODE) { $env:INTEG_SMS_PARTNER_CODE } else { "SMS_CORE" }),
    [string]$SharedSecret = $(if ($env:INTEG_SHARED_SECRET) { $env:INTEG_SHARED_SECRET } else { "dev-secret-change-in-prod" })
)

$ErrorActionPreference = "Stop"

function Sign-HmacPayload {
    param([string]$Secret, [long]$Epoch, [byte[]]$Body)
    $hmac = [System.Security.Cryptography.HMACSHA256]::new([System.Text.Encoding]::UTF8.GetBytes($Secret))
    $prefix = [System.Text.Encoding]::UTF8.GetBytes("$Epoch.")
    $inputBytes = [byte[]]::new($prefix.Length + $Body.Length)
    [Buffer]::BlockCopy($prefix, 0, $inputBytes, 0, $prefix.Length)
    if ($Body.Length -gt 0) {
        [Buffer]::BlockCopy($Body, 0, $inputBytes, $prefix.Length, $Body.Length)
    }
    $hash = $hmac.ComputeHash($inputBytes)
    return "v1=" + ([System.BitConverter]::ToString($hash) -replace "-", "").ToLowerInvariant()
}

function Assert-HttpStatus {
    param([string]$Name, [scriptblock]$Action, [int]$ExpectedStatus)
    try {
        $resp = & $Action
        if ($resp.StatusCode -ne $ExpectedStatus) {
            throw "$Name failed: expected HTTP $ExpectedStatus, got $($resp.StatusCode)"
        }
        Write-Host "[PASS] $Name -> HTTP $($resp.StatusCode)"
    } catch [System.Net.WebException] {
        $code = [int]$_.Exception.Response.StatusCode
        if ($code -ne $ExpectedStatus) {
            throw "$Name failed: expected HTTP $ExpectedStatus, got HTTP $code"
        }
        Write-Host "[PASS] $Name -> HTTP $code (expected reject)"
    } catch {
        $statusProp = $_.Exception.Response.StatusCode
        if ($statusProp -and ([int]$statusProp -eq $ExpectedStatus)) {
            Write-Host "[PASS] $Name -> HTTP $([int]$statusProp) (expected reject)"
        } else {
            throw
        }
    }
}

$now = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
$stale = $now - 600
$emptyBytes = [byte[]]@()
$sigNow = Sign-HmacPayload -Secret $SharedSecret -Epoch $now -Body $emptyBytes
$sigStale = Sign-HmacPayload -Secret $SharedSecret -Epoch $stale -Body $emptyBytes

Write-Host "=== Phase 6d Cross-System Contract & Chaos Drill ==="

# 1. Mutual Handshakes (200)
Assert-HttpStatus -Name "PMS handshake" -ExpectedStatus 200 -Action {
    Invoke-WebRequest -Method Post -Uri "$PmsBaseUrl/integration/v1/partners/handshake" -Headers @{
        "X-Partner-Code" = $SmsPartnerCode
        "X-Integration-Timestamp" = "$now"
        "X-Integration-Signature" = $sigNow
    } -UseBasicParsing
}

Assert-HttpStatus -Name "SMS handshake" -ExpectedStatus 200 -Action {
    Invoke-WebRequest -Method Post -Uri "$SmsBaseUrl/integration/v1/partners/handshake" -Headers @{
        "X-Partner-Code" = $PartnerCode
        "X-Integration-Timestamp" = "$now"
        "X-Integration-Signature" = $sigNow
    } -UseBasicParsing
}

# 2. HMAC Chaos: bad signature + expired timestamp (401 on both sides)
Assert-HttpStatus -Name "PMS invalid signature rejected" -ExpectedStatus 401 -Action {
    Invoke-WebRequest -Method Post -Uri "$PmsBaseUrl/integration/v1/partners/handshake" -Headers @{
        "X-Partner-Code" = $SmsPartnerCode
        "X-Integration-Timestamp" = "$now"
        "X-Integration-Signature" = "v1=0000000000000000000000000000000000000000000000000000000000000000"
    } -UseBasicParsing
}

Assert-HttpStatus -Name "SMS invalid signature rejected" -ExpectedStatus 401 -Action {
    Invoke-WebRequest -Method Post -Uri "$SmsBaseUrl/integration/v1/partners/handshake" -Headers @{
        "X-Partner-Code" = $PartnerCode
        "X-Integration-Timestamp" = "$now"
        "X-Integration-Signature" = "v1=0000000000000000000000000000000000000000000000000000000000000000"
    } -UseBasicParsing
}

Assert-HttpStatus -Name "PMS stale timestamp rejected" -ExpectedStatus 401 -Action {
    Invoke-WebRequest -Method Post -Uri "$PmsBaseUrl/integration/v1/partners/handshake" -Headers @{
        "X-Partner-Code" = $SmsPartnerCode
        "X-Integration-Timestamp" = "$stale"
        "X-Integration-Signature" = $sigStale
    } -UseBasicParsing
}

Assert-HttpStatus -Name "SMS stale timestamp rejected" -ExpectedStatus 401 -Action {
    Invoke-WebRequest -Method Post -Uri "$SmsBaseUrl/integration/v1/partners/handshake" -Headers @{
        "X-Partner-Code" = $PartnerCode
        "X-Integration-Timestamp" = "$stale"
        "X-Integration-Signature" = $sigStale
    } -UseBasicParsing
}

# 3. PMS Cost Digest endpoint (200)
Assert-HttpStatus -Name "PMS cost digest query" -ExpectedStatus 200 -Action {
    Invoke-WebRequest -Method Get -Uri "$PmsBaseUrl/integration/v1/costs/digest" -Headers @{
        "X-Partner-Code" = $SmsPartnerCode
        "X-Integration-Timestamp" = "$now"
        "X-Integration-Signature" = $sigNow
    } -UseBasicParsing
}

Write-Host "Cross-system integration & chaos drill PASSED."
