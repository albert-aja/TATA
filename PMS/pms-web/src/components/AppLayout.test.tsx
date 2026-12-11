import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";

const signOut = vi.fn().mockResolvedValue({});
vi.mock("../lib/supabaseClient", () => ({ supabase: { auth: { signOut: () => signOut() } } }));

import { useAuthStore } from "../store/authStore";
import { useThemeStore } from "../store/themeStore";
import AppLayout from "./AppLayout";

function renderLayout() {
  render(
    <MemoryRouter initialEntries={["/"]}>
      <Routes>
        <Route element={<AppLayout />}>
          <Route index element={<div>page body</div>} />
        </Route>
      </Routes>
    </MemoryRouter>,
  );
}

describe("AppLayout", () => {
  beforeEach(() => {
    signOut.mockClear();
    localStorage.clear();
    useThemeStore.setState({ mode: "light" });
    useAuthStore.setState({ profile: { id: "1", fullName: "Jane Operator", permissions: ["ORG_VIEW"], grants: [] }, loaded: true });
  });

  it("shows the user's name and only the navigation they are permitted to see", () => {
    renderLayout();
    expect(screen.getByText("Jane Operator")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /home/i })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /factories/i })).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /staff/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /roles/i })).not.toBeInTheDocument();
    expect(screen.getByText("page body")).toBeInTheDocument();
  });

  it("logs out through Supabase and clears the profile", async () => {
    renderLayout();
    await userEvent.click(screen.getByRole("button", { name: /account menu/i }));
    await userEvent.click(await screen.findByRole("menuitem", { name: /log out/i }));
    expect(signOut).toHaveBeenCalledTimes(1);
    expect(useAuthStore.getState().profile).toBeNull();
  });

  it("toggles and persists the theme", async () => {
    renderLayout();
    await userEvent.click(screen.getByRole("button", { name: /toggle theme/i }));
    expect(useThemeStore.getState().mode).toBe("dark");
    expect(localStorage.getItem("pms.theme")).toBe("dark");
  });
});
