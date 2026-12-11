import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render } from "@testing-library/react";
import { SnackbarProvider } from "notistack";
import type { ReactElement } from "react";
import { MemoryRouter, Route, Routes } from "react-router-dom";

/** Renders a page inside Query + Router providers at a given URL and route pattern. */
export function renderWithProviders(ui: ReactElement, opts: { path?: string; url?: string } = {}) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } });
  return render(
    <SnackbarProvider>
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[opts.url ?? "/"]}>
        <Routes>
          <Route path={opts.path ?? "/"} element={ui} />
          <Route path="*" element={<div>elsewhere</div>} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>
    </SnackbarProvider>,
  );
}
