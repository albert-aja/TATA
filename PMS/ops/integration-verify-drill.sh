#!/usr/bin/env bash
set -euo pipefail

PMS_BASE_URL="${PMS_BASE_URL:-http://localhost:8081}"
SMS_BASE_URL="${SMS_BASE_URL:-http://localhost:8080}"
PARTNER_CODE="${INTEG_PARTNER_CODE:-PMS_MAIN}"
SMS_PARTNER_CODE="${INTEG_SMS_PARTNER_CODE:-SMS_CORE}"
SHARED_SECRET="${INTEG_SHARED_SECRET:-dev-secret-change-in-prod}"

sign_hmac() {
  local epoch="$1"
  local hex
  hex="$(printf '%s.' "$epoch" | openssl dgst -sha256 -hmac "$SHARED_SECRET" | awk '{print $NF}')"
  echo "v1=${hex}"
}

check_status() {
  local name="$1"
  local expected="$2"
  shift 2
  local status
  status="$(curl -s -o /dev/null -w '%{http_code}' "$@")"
  if [[ "$status" != "$expected" ]]; then
    echo "[FAIL] ${name}: expected HTTP ${expected}, got HTTP ${status}" >&2
    exit 1
  fi
  echo "[PASS] ${name} -> HTTP ${status}"
}

now="$(date -u +%s)"
stale="$((now - 600))"
sig_now="$(sign_hmac "$now")"
sig_stale="$(sign_hmac "$stale")"

echo "=== Phase 6d Cross-System Contract & Chaos Drill ==="

check_status "PMS handshake" 200 -X POST "${PMS_BASE_URL}/integration/v1/partners/handshake" \
  -H "X-Partner-Code: ${SMS_PARTNER_CODE}" \
  -H "X-Integration-Timestamp: ${now}" \
  -H "X-Integration-Signature: ${sig_now}"

check_status "SMS handshake" 200 -X POST "${SMS_BASE_URL}/integration/v1/partners/handshake" \
  -H "X-Partner-Code: ${PARTNER_CODE}" \
  -H "X-Integration-Timestamp: ${now}" \
  -H "X-Integration-Signature: ${sig_now}"

check_status "PMS invalid signature rejected" 401 -X POST "${PMS_BASE_URL}/integration/v1/partners/handshake" \
  -H "X-Partner-Code: ${SMS_PARTNER_CODE}" \
  -H "X-Integration-Timestamp: ${now}" \
  -H "X-Integration-Signature: v1=0000000000000000000000000000000000000000000000000000000000000000"

check_status "SMS invalid signature rejected" 401 -X POST "${SMS_BASE_URL}/integration/v1/partners/handshake" \
  -H "X-Partner-Code: ${PARTNER_CODE}" \
  -H "X-Integration-Timestamp: ${now}" \
  -H "X-Integration-Signature: v1=0000000000000000000000000000000000000000000000000000000000000000"

check_status "PMS stale timestamp rejected" 401 -X POST "${PMS_BASE_URL}/integration/v1/partners/handshake" \
  -H "X-Partner-Code: ${SMS_PARTNER_CODE}" \
  -H "X-Integration-Timestamp: ${stale}" \
  -H "X-Integration-Signature: ${sig_stale}"

check_status "SMS stale timestamp rejected" 401 -X POST "${SMS_BASE_URL}/integration/v1/partners/handshake" \
  -H "X-Partner-Code: ${PARTNER_CODE}" \
  -H "X-Integration-Timestamp: ${stale}" \
  -H "X-Integration-Signature: ${sig_stale}"

check_status "PMS cost digest query" 200 -X GET "${PMS_BASE_URL}/integration/v1/costs/digest" \
  -H "X-Partner-Code: ${SMS_PARTNER_CODE}" \
  -H "X-Integration-Timestamp: ${now}" \
  -H "X-Integration-Signature: ${sig_now}"

echo "Cross-system integration & chaos drill PASSED."
