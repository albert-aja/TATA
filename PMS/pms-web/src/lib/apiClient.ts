import axios from "axios";
import { enqueueSnackbar } from "notistack";
import { useAuthStore } from "../store/authStore";
import { supabase } from "./supabaseClient";

export const apiClient = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL ?? "http://localhost:8081",
});

apiClient.interceptors.request.use(async (config) => {
  const { data } = await supabase.auth.getSession();
  const token = data.session?.access_token;
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

apiClient.interceptors.response.use(
  (response) => response,
  async (error) => {
    if (error.response?.status === 401) {
      // The session is not (or no longer) valid for PMS: leave and let ProtectedRoute send the user to login.
      await supabase.auth.signOut();
      useAuthStore.getState().clear();
    } else {
      const message = error.response?.data?.message ?? error.message ?? "Unexpected error";
      enqueueSnackbar(message, { variant: "error" });
    }
    return Promise.reject(error);
  },
);
