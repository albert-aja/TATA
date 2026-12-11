import { create } from "zustand";

export type ThemeMode = "light" | "dark";
const KEY = "pms.theme";

function initial(): ThemeMode {
  const saved = typeof localStorage !== "undefined" ? localStorage.getItem(KEY) : null;
  return saved === "dark" ? "dark" : "light";
}

interface ThemeState {
  mode: ThemeMode;
  toggle: () => void;
}

export const useThemeStore = create<ThemeState>((set, get) => ({
  mode: initial(),
  toggle: () => {
    const next: ThemeMode = get().mode === "light" ? "dark" : "light";
    localStorage.setItem(KEY, next);
    set({ mode: next });
  },
}));
