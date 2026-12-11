import { lazy, Suspense } from "react";
import { Navigate, Route, Routes } from "react-router-dom";
import AppLayout from "./components/AppLayout";
import PageSkeleton from "./components/PageSkeleton";
import ProtectedRoute from "./components/ProtectedRoute";
import { useSessionBootstrap } from "./hooks/useSessionBootstrap";

const LoginPage = lazy(() => import("./pages/LoginPage"));
const HomePage = lazy(() => import("./features/home/HomePage"));
const FactoryListPage = lazy(() => import("./features/org/FactoryListPage"));
const FactoryDetailPage = lazy(() => import("./features/org/FactoryDetailPage"));

export default function App() {
  useSessionBootstrap();
  return (
    <Suspense fallback={<PageSkeleton />}>
      <Routes>
        <Route path="/login" element={<LoginPage />} />
        <Route element={<ProtectedRoute><AppLayout /></ProtectedRoute>}>
          <Route index element={<HomePage />} />
          <Route path="admin/factories" element={<ProtectedRoute requiredPermission="ORG_VIEW"><FactoryListPage /></ProtectedRoute>} />
          <Route path="admin/factories/:id" element={<ProtectedRoute requiredPermission="ORG_VIEW"><FactoryDetailPage /></ProtectedRoute>} />
        </Route>
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </Suspense>
  );
}
