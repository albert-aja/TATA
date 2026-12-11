import { Route, Routes } from "react-router-dom";
import ProtectedRoute from "./components/ProtectedRoute";
import { useSessionBootstrap } from "./hooks/useSessionBootstrap";
import LoginPage from "./pages/LoginPage";

export default function App() {
  useSessionBootstrap();
  return (
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route path="/" element={<ProtectedRoute><div>Production Management</div></ProtectedRoute>} />
    </Routes>
  );
}
