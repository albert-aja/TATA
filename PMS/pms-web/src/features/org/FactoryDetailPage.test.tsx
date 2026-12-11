import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const factory = vi.fn();
const warehousesOfFactory = vi.fn();
const createWarehouse = vi.fn();
vi.mock("./api", () => ({
  orgApi: { factory: (id: string) => factory(id), warehousesOfFactory: (id: string) => warehousesOfFactory(id), createWarehouse: (id: string, v: unknown) => createWarehouse(id, v) },
}));

import { useAuthStore } from "../../store/authStore";
import FactoryDetailPage from "./FactoryDetailPage";
import { renderWithProviders } from "../../test/renderWithProviders";

function as(permissions: string[]) {
  useAuthStore.setState({ profile: { id: "1", fullName: "A", permissions, grants: [] }, loaded: true });
}
const open = () => renderWithProviders(<FactoryDetailPage />, { path: "/admin/factories/:id", url: "/admin/factories/f1" });

describe("FactoryDetailPage", () => {
  beforeEach(() => {
    factory.mockReset().mockResolvedValue({ id: "f1", code: "F1", name: "Plant One", legalEntityId: "le1", timezone: "UTC", active: true });
    warehousesOfFactory.mockReset().mockResolvedValue([{ id: "w1", factoryId: "f1", code: "RM", name: "Raw store", type: "RAW", active: true }]);
    createWarehouse.mockReset().mockResolvedValue({ id: "w2" });
  });

  it("shows the factory and its warehouses", async () => {
    as(["ORG_VIEW"]);
    open();
    expect(await screen.findByText("Plant One")).toBeInTheDocument();
    expect(await screen.findByText("Raw store")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /new warehouse/i })).not.toBeInTheDocument();
  });

  it("explains a 404 as not found or no access", async () => {
    as(["ORG_VIEW"]);
    factory.mockRejectedValue({ response: { status: 404 } });
    open();
    expect(await screen.findByText(/not found or you have no access/i)).toBeInTheDocument();
  });

  it("creates a warehouse with code, name and type for users with ORG_MANAGE", async () => {
    as(["ORG_VIEW", "ORG_MANAGE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /new warehouse/i }));
    await userEvent.type(screen.getByLabelText(/^code/i), "FG");
    await userEvent.type(screen.getByLabelText(/^name/i), "Finished goods");
    await userEvent.click(screen.getByRole("combobox", { name: /type/i }));
    await userEvent.click(await screen.findByRole("option", { name: "FG" }));
    await userEvent.click(screen.getByRole("button", { name: /create/i }));
    await waitFor(() => expect(createWarehouse).toHaveBeenCalledWith("f1", { code: "FG", name: "Finished goods", type: "FG" }));
  });

  it("requires code and name for a warehouse", async () => {
    as(["ORG_VIEW", "ORG_MANAGE"]);
    open();
    await userEvent.click(await screen.findByRole("button", { name: /new warehouse/i }));
    await userEvent.click(screen.getByRole("button", { name: /create/i }));
    expect(await screen.findByText(/code is required/i)).toBeInTheDocument();
    expect(createWarehouse).not.toHaveBeenCalled();
  });
});
