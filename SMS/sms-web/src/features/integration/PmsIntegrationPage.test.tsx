import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import PmsIntegrationPage from "./PmsIntegrationPage";
import { pmsIntegrationApi } from "./api";
import { storesApi } from "../stores/api";
import { setLanguage } from "../../lib/locale";

const mocks = vi.hoisted(() => ({ notify: vi.fn() }));
vi.mock("notistack", () => ({ useSnackbar: () => ({ enqueueSnackbar: mocks.notify }) }));
vi.mock("./api", () => ({
  pmsIntegrationApi: {
    listInboundShipments: vi.fn(),
    getInboundShipment: vi.fn(),
    remapInboundShipment: vi.fn(),
    receiveInboundShipment: vi.fn(),
    rejectInboundShipment: vi.fn(),
    listProductLinks: vi.fn(),
    createProductLink: vi.fn(),
    toggleProductLink: vi.fn(),
    listLocationLinks: vi.fn(),
    createLocationLink: vi.fn(),
    toggleLocationLink: vi.fn(),
    listPartners: vi.fn(),
    upsertPartner: vi.fn(),
    setPartnerEnabled: vi.fn(),
    listOutbox: vi.fn(),
    replayOutbox: vi.fn(),
  },
}));
vi.mock("../stores/api", () => ({
  storesApi: {
    list: vi.fn(),
  },
}));

describe("PmsIntegrationPage", () => {
  beforeEach(() => {
    setLanguage("en");
    vi.clearAllMocks();
    vi.mocked(pmsIntegrationApi.listInboundShipments).mockResolvedValue([
      {
        id: "inb-1",
        externalShipmentId: "11111111-1111-1111-1111-111111111111",
        externalShipmentNo: "SHP/FAC-1/2026/001",
        partnerCode: "PMS_MAIN",
        factoryRef: "FAC-1",
        shipToCode: "JKT-01",
        shipToName: "Jakarta Flagship",
        storeId: "st-1",
        storeCode: "JKT-01",
        storeName: "Jakarta Flagship",
        status: "EXPECTED",
        discrepancyFlag: "NONE",
        transferType: "INTERCOMPANY",
        fromLegalEntityRef: "LE-FAC",
        toLegalEntityRef: "LE-SMS",
        intercompanyAcknowledged: false,
        dispatchedAt: "2026-12-14T08:00:00Z",
        externalReceiptNo: null,
        receivedAt: null,
        lineCount: 1,
        unmappedLineCount: 0,
      },
    ]);
    vi.mocked(pmsIntegrationApi.getInboundShipment).mockResolvedValue({
      summary: {
        id: "inb-1",
        externalShipmentId: "11111111-1111-1111-1111-111111111111",
        externalShipmentNo: "SHP/FAC-1/2026/001",
        partnerCode: "PMS_MAIN",
        factoryRef: "FAC-1",
        shipToCode: "JKT-01",
        shipToName: "Jakarta Flagship",
        storeId: "st-1",
        storeCode: "JKT-01",
        storeName: "Jakarta Flagship",
        status: "EXPECTED",
        discrepancyFlag: "NONE",
        transferType: "INTERCOMPANY",
        fromLegalEntityRef: "LE-FAC",
        toLegalEntityRef: "LE-SMS",
        intercompanyAcknowledged: false,
        dispatchedAt: "2026-12-14T08:00:00Z",
        externalReceiptNo: null,
        receivedAt: null,
        lineCount: 1,
        unmappedLineCount: 0,
      },
      carrierRef: "JNE",
      vehicleRef: "B-1234",
      correlationId: null,
      notes: null,
      lines: [
        {
          id: "line-1",
          externalLineId: "22222222-2222-2222-2222-222222222222",
          lineNo: 1,
          pmsItemCode: "FG-TV-55",
          gtin: null,
          lotNo: "LOT-202612-001",
          manufacturedAt: null,
          expiresAt: null,
          palletCode: "PLT-001",
          baseUom: "EA",
          baseQty: 2,
          unitsPerBaseUom: 1,
          qtyExpected: 2,
          qtyReceived: 0,
          qtyRejected: 0,
          varianceReason: null,
          productVariantId: "var-1",
          variantSku: "TV-55-4K",
          variantName: "Smart TV 55",
          productLinkId: "lnk-1",
          serialRequired: false,
          status: "MAPPED",
          expectedSerials: [],
        },
      ],
    });
    vi.mocked(pmsIntegrationApi.receiveInboundShipment).mockResolvedValue({} as never);
    vi.mocked(pmsIntegrationApi.listProductLinks).mockResolvedValue([]);
    vi.mocked(pmsIntegrationApi.listLocationLinks).mockResolvedValue([]);
    vi.mocked(pmsIntegrationApi.listPartners).mockResolvedValue([]);
    vi.mocked(pmsIntegrationApi.listOutbox).mockResolvedValue([]);
    vi.mocked(storesApi.list).mockResolvedValue([]);
  });

  it("renders inbound shipments and submits goods receipt with intercompany ack", async () => {
    const user = userEvent.setup();
    render(<PmsIntegrationPage />);

    expect(await screen.findByText("SHP/FAC-1/2026/001")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Inspect / Receive" }));

    expect(await screen.findByText("Acknowledge intercompany transfer legal entity ownership change")).toBeInTheDocument();
    await user.click(screen.getByRole("checkbox", { name: "Acknowledge intercompany transfer legal entity ownership change" }));
    await user.click(screen.getByRole("button", { name: "Confirm Goods Receipt" }));

    await waitFor(() => {
      expect(pmsIntegrationApi.receiveInboundShipment).toHaveBeenCalledWith(
        "inb-1",
        expect.objectContaining({
          intercompanyAcknowledged: true,
          lines: [expect.objectContaining({ lineId: "line-1", qtyReceived: 2, qtyRejected: 0 })],
        }),
      );
    });
  });
});
