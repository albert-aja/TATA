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
const AdjustmentListPage = lazy(() => import("./features/inventory/AdjustmentListPage"));
const AdjustmentDetailPage = lazy(() => import("./features/inventory/AdjustmentDetailPage"));
const SupplierListPage = lazy(() => import("./features/procurement/SupplierListPage"));
const PoListPage = lazy(() => import("./features/procurement/PoListPage"));
const PoDetailPage = lazy(() => import("./features/procurement/PoDetailPage"));
const ReceiptListPage = lazy(() => import("./features/procurement/ReceiptListPage"));
const ReceiptFormPage = lazy(() => import("./features/procurement/ReceiptFormPage"));
const ReceiptDetailPage = lazy(() => import("./features/procurement/ReceiptDetailPage"));
const PalletListPage = lazy(() => import("./features/pallets/PalletListPage"));
const PalletDetailPage = lazy(() => import("./features/pallets/PalletDetailPage"));
const PutawayListPage = lazy(() => import("./features/pallets/PutawayListPage"));
const PutawayCreatePage = lazy(() => import("./features/pallets/PutawayCreatePage"));
const PutawayDetailPage = lazy(() => import("./features/pallets/PutawayDetailPage"));
const LedgerPage = lazy(() => import("./features/inventory/LedgerPage"));
const StockPage = lazy(() => import("./features/inventory/StockPage"));
const ItemListPage = lazy(() => import("./features/items/ItemListPage"));
const SetupPage = lazy(() => import("./features/items/SetupPage"));
const ItemDetailPage = lazy(() => import("./features/items/ItemDetailPage"));
const BomListPage = lazy(() => import("./features/bom/BomListPage"));
const BomDetailPage = lazy(() => import("./features/bom/BomDetailPage"));
const RoutingListPage = lazy(() => import("./features/routing/RoutingListPage"));
const RoutingDetailPage = lazy(() => import("./features/routing/RoutingDetailPage"));
const WorkOrderListPage = lazy(() => import("./features/wo/WorkOrderListPage"));
const WorkOrderDetailPage = lazy(() => import("./features/wo/WorkOrderDetailPage"));
const ShiftsPage = lazy(() => import("./features/shifts/ShiftsPage"));
const DowntimePage = lazy(() => import("./features/downtime/DowntimePage"));
const StationPage = lazy(() => import("./features/station/StationPage"));
const NotificationsPage = lazy(() => import("./features/notifications/NotificationsPage"));
const StaffListPage = lazy(() => import("./features/staff/StaffListPage"));
const RolesPage = lazy(() => import("./features/roles/RolesPage"));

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
          <Route path="warehouse/stock" element={<ProtectedRoute requiredPermission="INV_VIEW"><StockPage /></ProtectedRoute>} />
          <Route path="warehouse/ledger" element={<ProtectedRoute requiredPermission="INV_VIEW"><LedgerPage /></ProtectedRoute>} />
          <Route path="warehouse/adjustments" element={<ProtectedRoute requiredPermission="INV_VIEW"><AdjustmentListPage /></ProtectedRoute>} />
          <Route path="warehouse/adjustments/:id" element={<ProtectedRoute requiredPermission="INV_VIEW"><AdjustmentDetailPage /></ProtectedRoute>} />
          <Route path="procurement/suppliers" element={<ProtectedRoute requiredPermission="PROC_VIEW"><SupplierListPage /></ProtectedRoute>} />
          <Route path="procurement/purchase-orders" element={<ProtectedRoute requiredPermission="PROC_VIEW"><PoListPage /></ProtectedRoute>} />
          <Route path="procurement/purchase-orders/:id" element={<ProtectedRoute requiredPermission="PROC_VIEW"><PoDetailPage /></ProtectedRoute>} />
          <Route path="procurement/receipts" element={<ProtectedRoute requiredPermission="PROC_VIEW"><ReceiptListPage /></ProtectedRoute>} />
          <Route path="procurement/receipts/new" element={<ProtectedRoute requiredPermission="INV_RECEIVE"><ReceiptFormPage /></ProtectedRoute>} />
          <Route path="procurement/receipts/:id/edit" element={<ProtectedRoute requiredPermission="INV_RECEIVE"><ReceiptFormPage /></ProtectedRoute>} />
          <Route path="procurement/receipts/:id" element={<ProtectedRoute requiredPermission="PROC_VIEW"><ReceiptDetailPage /></ProtectedRoute>} />
          <Route path="warehouse/pallets" element={<ProtectedRoute requiredPermission="INV_VIEW"><PalletListPage /></ProtectedRoute>} />
          <Route path="warehouse/pallets/:id" element={<ProtectedRoute requiredPermission="INV_VIEW"><PalletDetailPage /></ProtectedRoute>} />
          <Route path="warehouse/putaway" element={<ProtectedRoute requiredPermission="INV_VIEW"><PutawayListPage /></ProtectedRoute>} />
          <Route path="warehouse/putaway/new" element={<ProtectedRoute requiredPermission="INV_PUTAWAY"><PutawayCreatePage /></ProtectedRoute>} />
          <Route path="warehouse/putaway/:id" element={<ProtectedRoute requiredPermission="INV_VIEW"><PutawayDetailPage /></ProtectedRoute>} />
          <Route path="items" element={<ProtectedRoute requiredPermission="ITEM_VIEW"><ItemListPage /></ProtectedRoute>} />
          <Route path="items/setup" element={<ProtectedRoute requiredPermission="ITEM_VIEW"><SetupPage /></ProtectedRoute>} />
          <Route path="items/:id" element={<ProtectedRoute requiredPermission="ITEM_VIEW"><ItemDetailPage /></ProtectedRoute>} />
          <Route path="bom" element={<ProtectedRoute requiredPermission="BOM_VIEW"><BomListPage /></ProtectedRoute>} />
          <Route path="bom/:id" element={<ProtectedRoute requiredPermission="BOM_VIEW"><BomDetailPage /></ProtectedRoute>} />
          <Route path="routing" element={<ProtectedRoute requiredPermission="ROUTING_VIEW"><RoutingListPage /></ProtectedRoute>} />
          <Route path="routing/:id" element={<ProtectedRoute requiredPermission="ROUTING_VIEW"><RoutingDetailPage /></ProtectedRoute>} />
          <Route path="work-orders" element={<ProtectedRoute requiredPermission="WO_VIEW"><WorkOrderListPage /></ProtectedRoute>} />
          <Route path="work-orders/:id" element={<ProtectedRoute requiredPermission="WO_VIEW"><WorkOrderDetailPage /></ProtectedRoute>} />
          <Route path="shifts" element={<ProtectedRoute requiredPermission="SHIFT_VIEW"><ShiftsPage /></ProtectedRoute>} />
          <Route path="downtime" element={<ProtectedRoute requiredPermission="DOWNTIME_VIEW"><DowntimePage /></ProtectedRoute>} />
          <Route path="notifications" element={<ProtectedRoute requiredPermission="NOTIF_VIEW"><NotificationsPage /></ProtectedRoute>} />
          <Route path="admin/staff" element={<ProtectedRoute requiredPermission="STAFF_VIEW" requireOrgWide="STAFF_VIEW"><StaffListPage /></ProtectedRoute>} />
          <Route path="admin/roles" element={<ProtectedRoute requiredPermission="STAFF_VIEW" requireOrgWide="STAFF_VIEW"><RolesPage /></ProtectedRoute>} />
        </Route>
        <Route path="/station" element={<ProtectedRoute requiredPermission="WO_VIEW"><StationPage /></ProtectedRoute>} />
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </Suspense>
  );
}
