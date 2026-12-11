import { screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";

vi.mock("./api", () => ({
  rolesApi: { list: vi.fn().mockResolvedValue([
    { id: "r1", code: "SUPER_ADMIN", name: "Super administrator", permissions: ["ORG_VIEW", "ORG_MANAGE"] },
    { id: "r2", code: "VIEWER", name: "Viewer", permissions: ["ORG_VIEW"] },
  ]) },
}));

import { renderWithProviders } from "../../test/renderWithProviders";
import RolesPage from "./RolesPage";

describe("RolesPage", () => {
  it("lists every role with its permissions", async () => {
    renderWithProviders(<RolesPage />);
    expect(await screen.findByText("SUPER_ADMIN")).toBeInTheDocument();
    expect(screen.getByText("ORG_MANAGE")).toBeInTheDocument();
    expect(screen.getByText("Viewer")).toBeInTheDocument();
    expect(screen.getAllByText("ORG_VIEW")).toHaveLength(2);
  });
});
