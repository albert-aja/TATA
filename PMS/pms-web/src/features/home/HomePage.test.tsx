import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";

const factories = vi.fn();
const warehouses = vi.fn();
vi.mock("./api", () => ({ homeApi: { factories: () => factories(), warehouses: () => warehouses() } }));

import { useAuthStore } from "../../store/authStore";
import HomePage from "./HomePage";

function renderHome() {
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <HomePage />
    </QueryClientProvider>,
  );
}

describe("HomePage", () => {
  beforeEach(() => {
    factories.mockResolvedValue([{ id: "f1" }, { id: "f2" }]);
    warehouses.mockResolvedValue([{ id: "w1" }, { id: "w2" }, { id: "w3" }]);
    useAuthStore.setState({
      profile: {
        id: "1", fullName: "Jane", permissions: ["ORG_VIEW"],
        grants: [{ roleCode: "FACTORY_MANAGER", scopeType: "FACTORY", scopeId: "f1", scopeName: "Plant One" }],
      },
      loaded: true,
    });
  });

  it("shows how many factories and warehouses the user can see", async () => {
    renderHome();
    await waitFor(() => expect(screen.getByTestId("factory-count")).toHaveTextContent("2"));
    await waitFor(() => expect(screen.getByTestId("warehouse-count")).toHaveTextContent("3"));
  });

  it("summarises the user's access with role, scope type and scope name", async () => {
    renderHome();
    expect(await screen.findByText(/FACTORY_MANAGER/)).toBeInTheDocument();
    expect(screen.getByText(/Plant One/)).toBeInTheDocument();
  });

  it("explains when the user has no active grants", async () => {
    useAuthStore.setState({ profile: { id: "1", fullName: "Jane", permissions: [], grants: [] } });
    renderHome();
    expect(await screen.findByText(/no active access/i)).toBeInTheDocument();
  });
});
