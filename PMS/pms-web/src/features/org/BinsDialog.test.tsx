import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const bins = vi.fn();
const createBin = vi.fn();
vi.mock("./api", () => ({
  orgApi: {
    bins: (id: string) => bins(id), createBin: (id: string, v: unknown) => createBin(id, v),
    factory: vi.fn().mockResolvedValue({ id: "fa", code: "FA", name: "Plant A", legalEntityId: "le", timezone: "UTC", active: true }),
    warehousesOfFactory: vi.fn().mockResolvedValue([{ id: "wa", factoryId: "fa", code: "RM", name: "Raw store", type: "RAW", active: true }]),
  },
}));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import BinsDialog from "./BinsDialog";
import FactoryDetailPage from "./FactoryDetailPage";

const warehouse = { id: "wa", factoryId: "fa", code: "RM", name: "Raw store", type: "RAW", active: true };
function as(permissions: string[]) {
  useAuthStore.setState({ profile: { id: "1", fullName: "A", permissions, orgWidePermissions: [], grants: [] }, loaded: true });
}

describe("BinsDialog", () => {
  beforeEach(() => {
    bins.mockReset().mockResolvedValue([{ id: "b1", warehouseId: "wa", code: "R1-A-01", zone: "Z1", aisle: "A", rack: "R1", level: "1", position: "01", binType: "SHELF", active: true }]);
    createBin.mockReset().mockResolvedValue({ id: "b2" });
  });

  it("lists the bins of the warehouse with their location parts", async () => {
    as(["ORG_VIEW"]);
    renderWithProviders(<BinsDialog warehouse={warehouse} open onClose={() => {}} />);
    const row = (await screen.findByText("R1-A-01")).closest("tr") as HTMLElement;
    expect(row).toHaveTextContent("Z1");
    expect(row).toHaveTextContent("SHELF");
    expect(bins).toHaveBeenCalledWith("wa");
  });

  it("hides the create form without ORG_MANAGE", async () => {
    as(["ORG_VIEW"]);
    renderWithProviders(<BinsDialog warehouse={warehouse} open onClose={() => {}} />);
    await screen.findByText("R1-A-01");
    expect(screen.queryByRole("button", { name: /add bin/i })).not.toBeInTheDocument();
  });

  it("requires a code and sends trimmed values", async () => {
    as(["ORG_VIEW", "ORG_MANAGE"]);
    renderWithProviders(<BinsDialog warehouse={warehouse} open onClose={() => {}} />);
    await screen.findByText("R1-A-01");
    await userEvent.click(screen.getByRole("button", { name: /add bin/i }));
    expect(await screen.findByText(/code is required/i)).toBeInTheDocument();
    expect(createBin).not.toHaveBeenCalled();
    await userEvent.type(screen.getByLabelText(/^code/i), "  R1-B  ");
    await userEvent.type(screen.getByLabelText(/^zone/i), "Z1");
    await userEvent.click(screen.getByRole("button", { name: /add bin/i }));
    await waitFor(() => expect(createBin).toHaveBeenCalledWith("wa", { code: "R1-B", zone: "Z1" }));
  });

  it("shows the server's message for a duplicate code", async () => {
    createBin.mockRejectedValue({ response: { status: 409, data: { message: "Bin code already exists in this warehouse: R1-A-01" } } });
    as(["ORG_VIEW", "ORG_MANAGE"]);
    renderWithProviders(<BinsDialog warehouse={warehouse} open onClose={() => {}} />);
    await screen.findByText("R1-A-01");
    await userEvent.type(screen.getByLabelText(/^code/i), "R1-A-01");
    await userEvent.click(screen.getByRole("button", { name: /add bin/i }));
    expect(await screen.findByText(/already exists in this warehouse/i)).toBeInTheDocument();
  });

  it("opens from the Bins button on the factory page", async () => {
    as(["ORG_VIEW"]);
    renderWithProviders(<FactoryDetailPage />, { path: "/admin/factories/:id", url: "/admin/factories/fa" });
    const row = (await screen.findByText("Raw store")).closest("tr") as HTMLElement;
    await userEvent.click(within(row).getByRole("button", { name: /bins/i }));
    expect(await screen.findByText("R1-A-01")).toBeInTheDocument();
  });
});
