import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { enqueueSnackbar } from "notistack";
import { orgApi } from "./api";
import type { BinInput, FactoryInput, LegalEntityInput, WarehouseInput } from "./types";

export const useLegalEntities = () => useQuery({ queryKey: ["legal-entities"], queryFn: orgApi.legalEntities });
export const useFactories = () => useQuery({ queryKey: ["factories"], queryFn: orgApi.factories });
export const useFactory = (id: string) => useQuery({ queryKey: ["factory", id], queryFn: () => orgApi.factory(id) });
export const useWarehouses = (factoryId: string) =>
  useQuery({ queryKey: ["warehouses", factoryId], queryFn: () => orgApi.warehousesOfFactory(factoryId) });

export function useCreateLegalEntity() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (input: LegalEntityInput) => orgApi.createLegalEntity(input),
    onSuccess: () => { void qc.invalidateQueries({ queryKey: ["legal-entities"] }); enqueueSnackbar("Legal entity created", { variant: "success" }); },
  });
}

export function useCreateFactory() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (input: FactoryInput) => orgApi.createFactory(input),
    onSuccess: () => { void qc.invalidateQueries({ queryKey: ["factories"] }); enqueueSnackbar("Factory created", { variant: "success" }); },
  });
}

export function useCreateWarehouse(factoryId: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (input: WarehouseInput) => orgApi.createWarehouse(factoryId, input),
    onSuccess: () => { void qc.invalidateQueries({ queryKey: ["warehouses", factoryId] }); enqueueSnackbar("Warehouse created", { variant: "success" }); },
  });
}

export const useBins = (warehouseId: string, enabled: boolean) =>
  useQuery({ queryKey: ["bins", warehouseId], queryFn: () => orgApi.bins(warehouseId), enabled });

export function useCreateBin(warehouseId: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (input: BinInput) => orgApi.createBin(warehouseId, input),
    onSuccess: () => { void qc.invalidateQueries({ queryKey: ["bins", warehouseId] }); enqueueSnackbar("Bin created", { variant: "success" }); },
  });
}
