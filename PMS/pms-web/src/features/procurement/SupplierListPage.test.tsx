import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const suppliers = vi.fn();
const createSupplier = vi.fn();
const updateSupplier = vi.fn();
const setActive = vi.fn();
vi.mock("./api", () => ({
  procurementApi: {
    suppliers: (a: unknown) => suppliers(a), createSupplier: (v: unknown) => createSupplier(v),
    updateSupplier: (id: string, v: unknown) => updateSupplier(id, v), setSupplierActive: (id: string, a: boolean) => setActive(id, a),
  },
}));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import SupplierListPage from "./SupplierListPage";

const rows = [
  { id: "s1", code: "ACME", name: "Acme Ltd", contact: "a@acme.test", paymentTerms: "Net 30", active: true, version: 0 },
  { id: "s2", code: "OLD", name: "Old Co", contact: null, paymentTerms: null, active: false, version: 3 },
];

function as(permissions: string[], orgWide: string[] = []) {
  useAuthStore.setState({ profile: { id: "me", fullName: "A", permissions, orgWidePermissions: orgWide, grants: [] }, loaded: true });
}

describe("SupplierListPage", () => {
  beforeEach(() => {
    suppliers.mockReset().mockResolvedValue(rows);
    createSupplier.mockReset().mockResolvedValue({});
    updateSupplier.mockReset().mockResolvedValue({});
    setActive.mockReset().mockResolvedValue({});
    as(["PROC_VIEW"]);
  });

  it("lists suppliers with their status", async () => {
    renderWithProviders(<SupplierListPage />);
    const acme = (await screen.findByText("ACME")).closest("tr") as HTMLElement;
    expect(acme).toHaveTextContent("Acme Ltd");
    expect(acme).toHaveTextContent("Net 30");
    expect((screen.getByText("OLD").closest("tr") as HTMLElement)).toHaveTextContent(/inactive/i);
  });

  it("filters by status", async () => {
    renderWithProviders(<SupplierListPage />);
    await screen.findByText("ACME");
    await userEvent.click(screen.getByRole("combobox", { name: /status/i }));
    await userEvent.click(await screen.findByRole("option", { name: /^active$/i }));
    await waitFor(() => expect(suppliers).toHaveBeenLastCalledWith(true));
  });

  it("hides management controls unless PROC_MANAGE is held organization-wide", async () => {
    as(["PROC_VIEW", "PROC_MANAGE"]);
    renderWithProviders(<SupplierListPage />);
    await screen.findByText("ACME");
    expect(screen.queryByRole("button", { name: /new supplier/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /deactivate/i })).not.toBeInTheDocument();
  });

  it("validates and creates a supplier", async () => {
    as(["PROC_VIEW", "PROC_MANAGE"], ["PROC_MANAGE"]);
    renderWithProviders(<SupplierListPage />);
    await screen.findByText("ACME");
    await userEvent.click(screen.getByRole("button", { name: /new supplier/i }));
    await userEvent.click(screen.getByRole("button", { name: /^create$/i }));
    expect(await screen.findByText(/code is required/i)).toBeInTheDocument();
    expect(await screen.findByText(/name is required/i)).toBeInTheDocument();
    expect(createSupplier).not.toHaveBeenCalled();
    await userEvent.type(screen.getByLabelText(/^code/i), "new1");
    await userEvent.type(screen.getByLabelText(/^name/i), "New Supplier");
    await userEvent.click(screen.getByRole("button", { name: /^create$/i }));
    await waitFor(() => expect(createSupplier).toHaveBeenCalledWith({ code: "NEW1", name: "New Supplier" }));
  });

  it("shows the server message for a duplicate code and keeps the dialog open", async () => {
    createSupplier.mockRejectedValue({ response: { status: 409, data: { message: "Supplier code already exists: ACME" } } });
    as(["PROC_VIEW", "PROC_MANAGE"], ["PROC_MANAGE"]);
    renderWithProviders(<SupplierListPage />);
    await screen.findByText("ACME");
    await userEvent.click(screen.getByRole("button", { name: /new supplier/i }));
    await userEvent.type(screen.getByLabelText(/^code/i), "acme");
    await userEvent.type(screen.getByLabelText(/^name/i), "Dup");
    await userEvent.click(screen.getByRole("button", { name: /^create$/i }));
    expect(await screen.findByText(/already exists: ACME/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /^create$/i })).toBeInTheDocument();
  });

  it("edits a supplier with its version and toggles active", async () => {
    as(["PROC_VIEW", "PROC_MANAGE"], ["PROC_MANAGE"]);
    renderWithProviders(<SupplierListPage />);
    const row = (await screen.findByText("ACME")).closest("tr") as HTMLElement;
    await userEvent.click(row.querySelector("button[aria-label='Edit ACME']") as HTMLElement);
    const name = screen.getByLabelText(/^name/i);
    await userEvent.clear(name);
    await userEvent.type(name, "Acme Intl");
    await userEvent.click(screen.getByRole("button", { name: /^save$/i }));
    await waitFor(() => expect(updateSupplier).toHaveBeenCalledWith("s1", expect.objectContaining({ name: "Acme Intl", version: 0 })));
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    await userEvent.click(screen.getByRole("button", { name: /deactivate acme/i }));
    await waitFor(() => expect(setActive).toHaveBeenCalledWith("s1", false));
    await userEvent.click(screen.getByRole("button", { name: /activate old/i }));
    await waitFor(() => expect(setActive).toHaveBeenCalledWith("s2", true));
  });
});
