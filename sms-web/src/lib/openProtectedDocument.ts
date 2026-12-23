import { apiClient } from "./apiClient";

/**
 * Print pages need the bearer token, which a plain window.open cannot send.
 * The tab is opened before the request so the browser does not block it.
 */
export async function openProtectedDocument(path: string): Promise<void> {
  const tab = window.open("", "_blank");
  if (tab) tab.opener = null;
  try {
    const { data } = await apiClient.get<Blob>(path, { responseType: "blob" });
    if (tab) tab.location.href = URL.createObjectURL(data);
  } catch {
    // apiClient already shows the error to the user
    tab?.close();
  }
}
