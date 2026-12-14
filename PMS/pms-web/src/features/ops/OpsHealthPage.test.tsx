import { cleanup, render, screen } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import OpsHealthPage from "./OpsHealthPage";

const mockOpsApi = vi.hoisted(() => ({
  healthSummary: vi.fn(),
}));

vi.mock("./api", () => ({ opsApi: mockOpsApi }));

describe("Phase 5d OpsHealthPage", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    cleanup();
  });

  it("renders system health metrics and recent scheduled job runs", async () => {
    mockOpsApi.healthSummary.mockResolvedValue({
      overallStatus: "DEGRADED",
      databaseUp: true,
      flywayVersion: "25",
      flywayDescription: "pilot hardening",
      storageWritable: true,
      storagePath: "/var/lib/pms/attachments",
      outbox: { pendingCount: 4, failedCount: 0, deadCount: 1, sentCount: 12 },
      recentJobs: [
        {
          id: "j1",
          jobName: "EXPIRY",
          instanceId: "pms-backend-1",
          startedAt: "2026-12-13T01:00:00Z",
          finishedAt: "2026-12-13T01:00:02Z",
          status: "SUCCEEDED",
          itemsProcessed: 5,
          errorMessage: null,
        },
      ],
      checkedAt: "2026-12-13T01:05:00Z",
    });

    const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={qc}>
        <OpsHealthPage />
      </QueryClientProvider>,
    );

    expect(await screen.findByText("DEGRADED")).toBeTruthy();
    expect(screen.getByText("Flyway V25")).toBeTruthy();
    expect(screen.getByText("Dead: 1")).toBeTruthy();
    expect(screen.getByText("EXPIRY")).toBeTruthy();
    expect(screen.getByText("SUCCEEDED")).toBeTruthy();
  });
});
