import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const create = vi.fn();
vi.mock("./api", () => ({ staffApi: { create: (v: unknown) => create(v) } }));

import { renderWithProviders } from "../../test/renderWithProviders";
import StaffFormDialog from "./StaffFormDialog";

describe("StaffFormDialog", () => {
  beforeEach(() => create.mockReset().mockResolvedValue({ id: "s1" }));

  it("requires issuer, subject and full name", async () => {
    renderWithProviders(<StaffFormDialog open onClose={() => {}} />);
    await userEvent.click(screen.getByRole("button", { name: /create/i }));
    expect(await screen.findByText(/issuer is required/i)).toBeInTheDocument();
    expect(screen.getByText(/subject is required/i)).toBeInTheDocument();
    expect(screen.getByText(/full name is required/i)).toBeInTheDocument();
    expect(create).not.toHaveBeenCalled();
  });

  it("rejects a malformed email", async () => {
    renderWithProviders(<StaffFormDialog open onClose={() => {}} />);
    await userEvent.type(screen.getByLabelText(/^issuer/i), "https://idp/auth/v1");
    await userEvent.type(screen.getByLabelText(/^subject/i), "abc");
    await userEvent.type(screen.getByLabelText(/full name/i), "Jane");
    await userEvent.type(screen.getByLabelText(/^email/i), "not-an-email");
    await userEvent.click(screen.getByRole("button", { name: /create/i }));
    expect(await screen.findByText(/valid email/i)).toBeInTheDocument();
    expect(create).not.toHaveBeenCalled();
  });

  it("submits the identity and name, omitting an empty email", async () => {
    renderWithProviders(<StaffFormDialog open onClose={() => {}} />);
    await userEvent.type(screen.getByLabelText(/^issuer/i), "https://idp/auth/v1");
    await userEvent.type(screen.getByLabelText(/^subject/i), "user-123");
    await userEvent.type(screen.getByLabelText(/full name/i), "Jane Operator");
    await userEvent.click(screen.getByRole("button", { name: /create/i }));
    await waitFor(() => expect(create).toHaveBeenCalledWith({ issuer: "https://idp/auth/v1", subject: "user-123", fullName: "Jane Operator", email: undefined }));
  });
});
