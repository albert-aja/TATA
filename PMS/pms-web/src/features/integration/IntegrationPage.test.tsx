import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { useAuthStore } from "../../store/authStore";
import IntegrationPage from "./IntegrationPage";

const mockIntegrationApi = vi.hoisted(() => ({
  partners: vi.fn(),
  outbox: vi.fn(),
  reconciliations: vi.fn(),
  replayOutbox: vi.fn(),
  resolveReconciliation: vi.fn(),
}));

vi.mock("./api", () => ({ integrationApi: mockIntegrationApi }));

function setUser(permissions: string[], orgWide: string[] = permissions) {
  useAuthStore.getState().setProfile({
    id: "u1",
    fullName: "Integrator",
    email: "integ@pms.local",
    permissions,
    orgWidePermissions: orgWide,
    grants: [],
  });
  useAuthStore.getState().setLoaded(true);
}

describe("Phase 6a IntegrationPage", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    cleanup();
    mockIntegrationApi.partners.mockResolvedValue([
      {
        id: "p1",
        code: "SMS_CORE",
        type: "RETAIL_ERP",
        baseUrl: "http://sms:8080",
        enabled: true,
        authMode: "HMAC_SHA256",
        secretRef: "sms-key",
        supportedVersions: "v1",
        secretConfigured: true,
        version: 1,
        createdAt: "2026-12-14T00:00:00Z",
      },
    ]);
    mockIntegrationApi.outbox.mockResolvedValue([
      {
        id: "o1",
        eventId: "e1",
        eventType: "pms.shipment.dispatched",
        eventVersion: 1,
        aggregateType: "SHIPMENT",
        aggregateId: "s1",
        aggregateVersion: 1,
        partnerId: "p1",
        partnerCode: "SMS_CORE",
        status: "DEAD",
        attempts: 5,
        nextAttemptAt: "2026-12-14T00:00:00Z",
        lastError: "503",
        createdAt: "2026-12-14T00:00:00Z",
        sentAt: null,
      },
    ]);
    mockIntegrationApi.reconciliations.mockResolvedValue([
      {
        id: "r1",
        shipmentId: "s1",
        shipmentNo: "SHP/FA/12/2026/0001",
        partnerId: "p1",
        partnerCode: "SMS_CORE",
        externalReceiptId: "ir1",
        externalReceiptNo: "INB-1",
        status: "VARIANCE_OPEN",
        varianceSummaryJson: "[]",
        resolutionNote: null,
        resolvedBy: null,
        resolvedAt: null,
        lastEventId: "e2",
        updatedAt: "2026-12-14T00:00:00Z",
      },
    ]);
    mockIntegrationApi.replayOutbox.mockResolvedValue({});
  });

  function renderPage() {
    const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    return render(
      <QueryClientProvider client={qc}>
        <IntegrationPage />
      </QueryClientProvider>,
    );
  }

  it("renders partners and replays dead outbox events for org-wide INTEG_MANAGE", async () => {
    setUser(["INTEG_VIEW", "INTEG_MANAGE"]);
    renderPage();

    expect(await screen.findByText("SMS_CORE")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Add partner" })).toBeTruthy();

    await userEvent.click(screen.getByRole("tab", { name: "Outbox & dead-letter" }));
    expect(await screen.findByText("pms.shipment.dispatched v1")).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "Replay" }));
    await waitFor(() => expect(mockIntegrationApi.replayOutbox).toHaveBeenCalledWith("o1"));
  });

  it("hides mutation controls when INTEG_MANAGE is absent", async () => {
    setUser(["INTEG_VIEW"]);
    renderPage();

    expect(await screen.findByText("SMS_CORE")).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Add partner" })).toBeNull();
  });
});
