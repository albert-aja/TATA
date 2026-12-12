import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";

const listNotifs = vi.fn();
const markRead = vi.fn();
const markAllRead = vi.fn();

vi.mock("./api", () => ({
  notificationsApi: {
    list: (p: unknown) => listNotifs(p),
    unreadCount: vi.fn().mockResolvedValue(1),
    markRead: (id: string) => markRead(id),
    markAllRead: () => markAllRead(),
  },
}));

import { renderWithProviders } from "../../test/renderWithProviders";
import { useAuthStore } from "../../store/authStore";
import NotificationsPage from "./NotificationsPage";

describe("NotificationsPage", () => {
  beforeEach(() => {
    useAuthStore.setState({
      profile: { id: "u", fullName: "U", permissions: ["NOTIF_VIEW"], orgWidePermissions: [], grants: [] },
      loaded: true,
    });
    listNotifs.mockReset().mockResolvedValue([
      {
        id: "n1",
        factoryId: "fa",
        type: "LOW_STOCK",
        title: "Low stock: RM-01",
        body: "Below reorder point",
        entityType: "REPLENISHMENT_SIGNAL",
        entityId: "s1",
        readAt: null,
        createdAt: "2026-12-12T10:00:00Z",
      },
      {
        id: "n2",
        factoryId: "fa",
        type: "WO_ON_HOLD",
        title: "Work order on hold: WO-1",
        body: "Machine down",
        entityType: "WORK_ORDER",
        entityId: "w1",
        readAt: "2026-12-12T10:05:00Z",
        createdAt: "2026-12-12T09:50:00Z",
      },
    ]);
    markRead.mockReset().mockResolvedValue({});
    markAllRead.mockReset().mockResolvedValue({ markedRead: 1 });
  });

  it("renders unread and read notifications and marks individual or all read", async () => {
    renderWithProviders(<NotificationsPage />);
    expect(await screen.findByText("Low stock: RM-01")).toBeInTheDocument();
    expect(screen.getByText("Work order on hold: WO-1")).toBeInTheDocument();

    await userEvent.click(screen.getByRole("button", { name: /^mark read$/i }));
    await vi.waitFor(() => expect(markRead).toHaveBeenCalledWith("n1"));

    await userEvent.click(screen.getByRole("button", { name: /mark all read/i }));
    await vi.waitFor(() => expect(markAllRead).toHaveBeenCalledTimes(1));

    await userEvent.click(screen.getByLabelText("Unread only"));
    await vi.waitFor(() => expect(listNotifs).toHaveBeenLastCalledWith({ unreadOnly: true }));
  });
});
