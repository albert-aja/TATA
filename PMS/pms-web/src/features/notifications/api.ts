import { apiClient } from "../../lib/apiClient";
import type { NotificationItem } from "./types";

export const notificationsApi = {
  list: (params: { unreadOnly?: boolean; page?: number; size?: number } = {}) =>
    apiClient.get<NotificationItem[]>("/api/v1/notifications", { params }).then((r) => r.data),
  unreadCount: () =>
    apiClient.get<{ count: number }>("/api/v1/notifications/unread-count").then((r) => r.data.count),
  markRead: (id: string) =>
    apiClient.post<NotificationItem>(`/api/v1/notifications/${id}/read`).then((r) => r.data),
  markAllRead: () =>
    apiClient.post<{ markedRead: number }>("/api/v1/notifications/read-all").then((r) => r.data),
};
