import http from "k6/http";
import { check, sleep } from "k6";

// Pilot load test aligned with docs/architecture/11-non-functional-and-security.md §1.1
// Usage: k6 run -e PMS_BASE_URL=http://localhost:8081 -e PMS_TOKEN=<jwt> PMS/ops/load-test-k6.js
export const options = {
  stages: [
    { duration: "30s", target: 20 },
    { duration: "2m", target: 50 },
    { duration: "30s", target: 0 },
  ],
  thresholds: {
    http_req_failed: ["rate<0.01"],
    "http_req_duration{kind:read}": ["p(95)<500", "p(99)<2000"],
  },
};

const BASE = __ENV.PMS_BASE_URL || "http://localhost:8081";
const TOKEN = __ENV.PMS_TOKEN || "";

export default function () {
  const headers = TOKEN ? { Authorization: `Bearer ${TOKEN}` } : {};
  const health = http.get(`${BASE}/actuator/health/readiness`, { tags: { kind: "read" } });
  check(health, { "health 200": (r) => r.status === 200 });

  if (TOKEN) {
    const wo = http.get(`${BASE}/api/v1/work-orders?page=0&size=20`, { headers, tags: { kind: "read" } });
    check(wo, { "wo list 200": (r) => r.status === 200 });

    const stock = http.get(`${BASE}/api/v1/inventory/stock`, { headers, tags: { kind: "read" } });
    check(stock, { "stock 200": (r) => r.status === 200 });
  }

  sleep(0.5);
}
