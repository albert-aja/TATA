import { afterEach, describe, expect, it, vi } from "vitest";
import { apiClient } from "./apiClient";
import { openProtectedDocument } from "./openProtectedDocument";

describe("openProtectedDocument", () => {
  afterEach(() => vi.restoreAllMocks());

  const fakeWindow = () => ({ location: { href: "" }, close: vi.fn(), opener: {} as unknown });

  it("fetches with the signed-in client and shows the result in a detached tab", async () => {
    const win = fakeWindow();
    vi.spyOn(window, "open").mockReturnValue(win as unknown as Window);
    const get = vi.spyOn(apiClient, "get").mockResolvedValue({ data: new Blob(["x"]) });
    URL.createObjectURL = vi.fn(() => "blob:doc");

    await openProtectedDocument("/api/documents/print/invoice/1");

    expect(get).toHaveBeenCalledWith("/api/documents/print/invoice/1", { responseType: "blob" });
    expect(win.location.href).toBe("blob:doc");
    expect(win.opener).toBeNull();
  });

  it("closes the blank tab when the request is refused", async () => {
    const win = fakeWindow();
    vi.spyOn(window, "open").mockReturnValue(win as unknown as Window);
    vi.spyOn(apiClient, "get").mockRejectedValue(new Error("403"));

    await openProtectedDocument("/api/documents/print/invoice/1");

    expect(win.close).toHaveBeenCalled();
  });
});
