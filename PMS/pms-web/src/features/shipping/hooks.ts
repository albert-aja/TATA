import { useQuery } from "@tanstack/react-query";
import { shippingApi } from "./api";
import type { ShipmentStatus } from "./types";

export function shipmentStatusColor(status: ShipmentStatus): "default" | "info" | "warning" | "success" | "error" {
  switch (status) {
    case "DRAFT":
      return "default";
    case "PICKED":
    case "STAGED":
    case "LOADED":
      return "info";
    case "DISPATCHED":
    case "RECEIVED_PARTIAL":
      return "warning";
    case "RECEIVED_FULL":
    case "CLOSED":
      return "success";
    case "CANCELLED":
      return "error";
  }
}

export function useShipToParties(params: { activeOnly?: boolean; type?: string } = {}) {
  return useQuery({ queryKey: ["ship-to-parties", params], queryFn: () => shippingApi.parties(params) });
}

export function useShipments(params: { factoryId?: string; warehouseId?: string; status?: string; transferType?: string }) {
  return useQuery({ queryKey: ["shipments", params], queryFn: () => shippingApi.shipments(params) });
}

export function useShipmentDetail(id: string) {
  return useQuery({ queryKey: ["shipment", id], queryFn: () => shippingApi.shipment(id), enabled: !!id });
}
