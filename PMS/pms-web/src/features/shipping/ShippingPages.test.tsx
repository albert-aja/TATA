import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { useAuthStore } from "../../store/authStore";
import ShipToPartyListPage from "./ShipToPartyListPage";
import ShipmentDetailPage from "./ShipmentDetailPage";
import ShipmentListPage from "./ShipmentListPage";

const mockShippingApi = vi.hoisted(() => ({
  parties: vi.fn(),
  shipments: vi.fn(),
  shipment: vi.fn(),
  dispatch: vi.fn(),
  confirmReceipt: vi.fn(),
}));

vi.mock("./api", () => ({ shippingApi: mockShippingApi }));
vi.mock("../org/api", () => ({
  orgApi: {
    factories: vi.fn().mockResolvedValue([{ id: "f1", code: "FA", name: "Factory A" }]),
    warehouses: vi.fn().mockResolvedValue([{ id: "w1", code: "W1", name: "Warehouse 1" }]),
  },
}));
vi.mock("../pallets/api", () => ({ palletsApi: { pallets: vi.fn().mockResolvedValue([]) } }));
vi.mock("../items/api", () => ({ itemsApi: { list: vi.fn().mockResolvedValue([]) } }));

function setUser(permissions: string[], orgWidePermissions: string[] = []) {
  useAuthStore.getState().setProfile({
    id: "u1",
    fullName: "Dispatcher",
    email: "ship@pms.local",
    permissions,
    orgWidePermissions,
    grants: [],
  });
  useAuthStore.getState().setLoaded(true);
}

describe("Phase 5a Shipping Pages", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    cleanup();
    mockShippingApi.parties.mockResolvedValue([
      { id: "pt1", type: "STORE", code: "ST-1", name: "Store 1", legalEntityRef: "LE-RETAIL", active: true },
    ]);
    mockShippingApi.shipments.mockResolvedValue([
      {
        id: "sh1",
        no: "SHP/FA/12/2026/0001",
        factoryId: "f1",
        warehouseId: "w1",
        shipToPartyId: "pt1",
        shipToCode: "ST-1",
        shipToName: "Store 1",
        shipToType: "STORE",
        transferType: "INTERCOMPANY",
        fromLegalEntityRef: "LE-MFG",
        toLegalEntityRef: "LE-RETAIL",
        status: "LOADED",
      },
    ]);
    mockShippingApi.shipment.mockResolvedValue({
      id: "sh1",
      no: "SHP/FA/12/2026/0001",
      factoryId: "f1",
      warehouseId: "w1",
      shipToPartyId: "pt1",
      shipToCode: "ST-1",
      shipToName: "Store 1",
      shipToType: "STORE",
      transferType: "INTERCOMPANY",
      fromLegalEntityId: "le1",
      fromLegalEntityRef: "LE-MFG",
      toLegalEntityRef: "LE-RETAIL",
      status: "LOADED",
      correlationId: "c1",
      pallets: [],
      lines: [
        {
          id: "l1",
          lineNo: 1,
          itemId: "i1",
          itemCode: "TV-55",
          itemName: "TV 55",
          inventoryClass: "FG",
          qty: 2,
          uom: "PCS",
          qtyBase: 2,
          baseUom: "PCS",
          receivedQtyBase: 0,
          serials: ["S1", "S2"],
        },
      ],
    });
    mockShippingApi.dispatch.mockResolvedValue({});
  });

  it("ShipToPartyListPage requires org-wide SHIP_MANAGE for creation", async () => {
    setUser(["SHIP_VIEW", "SHIP_MANAGE"], []);
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <MemoryRouter><ShipToPartyListPage /></MemoryRouter>
      </QueryClientProvider>,
    );
    expect(await screen.findByText("ST-1")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /new ship-to party/i })).not.toBeInTheDocument();

    cleanup();
    setUser(["SHIP_VIEW", "SHIP_MANAGE"], ["SHIP_MANAGE"]);
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <MemoryRouter><ShipToPartyListPage /></MemoryRouter>
      </QueryClientProvider>,
    );
    expect(await screen.findByRole("button", { name: /new ship-to party/i })).toBeInTheDocument();
  });

  it("ShipmentListPage lists shipments and gates New shipment on SHIP_MANAGE", async () => {
    setUser(["SHIP_VIEW"]);
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <MemoryRouter><ShipmentListPage /></MemoryRouter>
      </QueryClientProvider>,
    );
    expect(await screen.findByText("SHP/FA/12/2026/0001")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /new shipment/i })).not.toBeInTheDocument();
  });

  it("ShipmentDetailPage gates intercompany Dispatch on SHIP_INTERCOMPANY and sends Idempotency-Key", async () => {
    setUser(["SHIP_VIEW", "SHIP_DISPATCH"]);
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <MemoryRouter initialEntries={["/shipping/shipments/sh1"]}>
          <Routes><Route path="/shipping/shipments/:id" element={<ShipmentDetailPage />} /></Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );
    expect(await screen.findByText("TV-55 — TV 55")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /^dispatch$/i })).not.toBeInTheDocument();

    cleanup();
    setUser(["SHIP_VIEW", "SHIP_DISPATCH", "SHIP_INTERCOMPANY"]);
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <MemoryRouter initialEntries={["/shipping/shipments/sh1"]}>
          <Routes><Route path="/shipping/shipments/:id" element={<ShipmentDetailPage />} /></Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );
    const dispBtn = await screen.findByRole("button", { name: /^dispatch$/i });
    await userEvent.click(dispBtn);
    await waitFor(() => expect(mockShippingApi.dispatch).toHaveBeenCalledWith("sh1", expect.any(String)));
  });
});
