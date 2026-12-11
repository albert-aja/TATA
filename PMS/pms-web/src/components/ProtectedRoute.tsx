import type { ReactNode } from "react";
import { Navigate } from "react-router-dom";
import { Box, CircularProgress } from "@mui/material";
import { useAuthStore } from "../store/authStore";

interface Props {
  children: ReactNode;
  requiredPermission?: string;
  /** Permission that must be held organization-wide (not only for one factory). */
  requireOrgWide?: string;
}

export default function ProtectedRoute({ children, requiredPermission, requireOrgWide }: Props) {
  const profile = useAuthStore((s) => s.profile);
  const loaded = useAuthStore((s) => s.loaded);
  const hasPermission = useAuthStore((s) => s.hasPermission);
  const hasOrgWide = useAuthStore((s) => s.hasOrgWide);

  if (!loaded) {
    return (
      <Box sx={{ display: "flex", justifyContent: "center", alignItems: "center", minHeight: "100vh" }}>
        <CircularProgress />
      </Box>
    );
  }
  if (!profile) return <Navigate to="/login" replace />;
  if (requiredPermission && !hasPermission(requiredPermission)) return <Navigate to="/" replace />;
  if (requireOrgWide && !hasOrgWide(requireOrgWide)) return <Navigate to="/" replace />;
  return <>{children}</>;
}
