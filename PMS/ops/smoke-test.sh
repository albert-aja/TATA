#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${PMS_BASE_URL:-http://localhost:8081}"
ORIGIN="${PMS_WEB_ORIGIN:-http://localhost:5174}"

echo "Checking liveness & readiness on $BASE_URL..."
curl -fsS "$BASE_URL/actuator/health/liveness" | grep -q '"status":"UP"'
curl -fsS "$BASE_URL/actuator/health/readiness" | grep -q '"status":"UP"'

echo "Checking X-Correlation-Id propagation..."
CID="smoke-$(date +%s)"
curl -fsSI -H "X-Correlation-Id: $CID" "$BASE_URL/actuator/health/readiness" | tr -d '\r' | grep -qi "^X-Correlation-Id: $CID$"

echo "Checking CORS preflight for Idempotency-Key & X-Correlation-Id..."
curl -fsSI -X OPTIONS "$BASE_URL/api/v1/shipments" \
  -H "Origin: $ORIGIN" \
  -H "Access-Control-Request-Method: POST" \
  -H "Access-Control-Request-Headers: authorization,content-type,idempotency-key,x-correlation-id" \
  | grep -qi "Access-Control-Allow-Origin: $ORIGIN"

if [[ -n "${PMS_TOKEN:-}" ]]; then
  echo "Checking /api/v1/ops/health-summary..."
  curl -fsS -H "Authorization: Bearer $PMS_TOKEN" "$BASE_URL/api/v1/ops/health-summary" | grep -q '"overallStatus"'
fi

echo "Smoke tests PASSED."
