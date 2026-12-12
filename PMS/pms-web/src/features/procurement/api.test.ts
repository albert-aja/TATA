import { beforeEach, describe, expect, it, vi } from "vitest";

const post = vi.fn();
vi.mock("../../lib/apiClient", () => ({ apiClient: { post: (...a: unknown[]) => post(...a), get: vi.fn(), put: vi.fn() } }));

import { procurementApi } from "./api";

describe("procurementApi", () => {
  beforeEach(() => post.mockReset().mockResolvedValue({ data: {} }));

  it("sends an Idempotency-Key header when posting a receipt, and a different one per attempt", async () => {
    await procurementApi.postReceipt("r1");
    await procurementApi.postReceipt("r1");
    const keys = post.mock.calls.map((c) => (c[2] as { headers: Record<string, string> }).headers["Idempotency-Key"]);
    expect(keys[0]).toMatch(/^[0-9a-f-]{36}$/);
    expect(keys[1]).not.toBe(keys[0]);
  });

  it("lets a caller retry with the same key", async () => {
    await procurementApi.postReceipt("r1", "11111111-1111-4111-8111-111111111111");
    expect((post.mock.calls[0][2] as { headers: Record<string, string> }).headers["Idempotency-Key"]).toBe("11111111-1111-4111-8111-111111111111");
    expect(post.mock.calls[0][0]).toBe("/api/v1/goods-receipts/r1/post");
  });
});
