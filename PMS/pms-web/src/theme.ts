import { createTheme, type Theme } from "@mui/material/styles";
import type { ThemeMode } from "./store/themeStore";

export function getAppTheme(mode: ThemeMode): Theme {
  const dark = mode === "dark";
  return createTheme({
    palette: {
      mode,
      primary: { main: dark ? "#818cf8" : "#4f46e5" },
      secondary: { main: dark ? "#34d399" : "#059669" },
      background: { default: dark ? "#0f1220" : "#f8fafc", paper: dark ? "#171b2e" : "#ffffff" },
    },
    typography: { fontFamily: 'Inter, -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif', fontSize: 14 },
    shape: { borderRadius: 8 },
  });
}
