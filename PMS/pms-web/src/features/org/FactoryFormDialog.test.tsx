import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const createFactory = vi.fn();
const legalEntities = vi.fn();
vi.mock("./api", () => ({ orgApi: { createFactory: (v: unknown) => createFactory(v), legalEntities: () => legalEntities() } }));

import FactoryFormDialog from "./FactoryFormDialog";
import { renderWithProviders } from "../../test/renderWithProviders";

describe("FactoryFormDialog", () => {
  beforeEach(() => {
    createFactory.mockReset().mockResolvedValue({ id: "f1" });
    legalEntities.mockResolvedValue([{ id: "le1", code: "LE1", name: "Legal One", active: true }]);
  });

  it("blocks submit and shows messages when required fields are empty", async () => {
    renderWithProviders(<FactoryFormDialog open onClose={() => {}} />);
    await userEvent.click(screen.getByRole("button", { name: /create/i }));
    expect(await screen.findByText(/code is required/i)).toBeInTheDocument();
    expect(screen.getByText(/name is required/i)).toBeInTheDocument();
    expect(screen.getByText(/select a legal entity/i)).toBeInTheDocument();
    expect(createFactory).not.toHaveBeenCalled();
  });

  it("rejects a code longer than 30 characters", async () => {
    renderWithProviders(<FactoryFormDialog open onClose={() => {}} />);
    await userEvent.type(screen.getByLabelText(/^code/i), "X".repeat(31));
    await userEvent.type(screen.getByLabelText(/^name/i), "Plant");
    await userEvent.click(screen.getByRole("button", { name: /create/i }));
    expect(await screen.findByText(/at most 30/i)).toBeInTheDocument();
    expect(createFactory).not.toHaveBeenCalled();
  });

  it("submits the entered values with the chosen legal entity", async () => {
    const onClose = vi.fn();
    renderWithProviders(<FactoryFormDialog open onClose={onClose} />);
    await userEvent.type(screen.getByLabelText(/^code/i), "F9");
    await userEvent.type(screen.getByLabelText(/^name/i), "Plant Nine");
    await userEvent.click(screen.getByRole("combobox", { name: /legal entity/i }));
    await userEvent.click(await screen.findByRole("option", { name: /LE1/ }));
    await userEvent.click(screen.getByRole("button", { name: /create/i }));
    await waitFor(() => expect(createFactory).toHaveBeenCalledWith(expect.objectContaining({ code: "F9", name: "Plant Nine", legalEntityId: "le1" })));
    await waitFor(() => expect(onClose).toHaveBeenCalled());
  });
});
