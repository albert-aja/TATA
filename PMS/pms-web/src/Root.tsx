import { QueryClientProvider } from "@tanstack/react-query";
import { BrowserRouter } from "react-router-dom";
import { SnackbarProvider } from "notistack";
import { CssBaseline, ThemeProvider } from "@mui/material";
import App from "./App";
import { queryClient } from "./lib/queryClient";
import { useThemeStore } from "./store/themeStore";
import { getAppTheme } from "./theme";

export default function Root() {
  const mode = useThemeStore((s) => s.mode);
  return (
    <ThemeProvider theme={getAppTheme(mode)}>
      <CssBaseline />
      <SnackbarProvider maxSnack={3} anchorOrigin={{ vertical: "bottom", horizontal: "right" }}>
        <QueryClientProvider client={queryClient}>
          <BrowserRouter>
            <App />
          </BrowserRouter>
        </QueryClientProvider>
      </SnackbarProvider>
    </ThemeProvider>
  );
}
