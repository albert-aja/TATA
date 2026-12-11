import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { enqueueSnackbar } from "notistack";
import { itemsApi } from "./api";
import type { ItemFactoryInput, ItemInput, ItemListParams, ItemUpdateInput } from "./types";

export const useItems = (params: ItemListParams) => useQuery({ queryKey: ["items", params], queryFn: () => itemsApi.list(params) });
export const useItem = (id: string) => useQuery({ queryKey: ["item", id], queryFn: () => itemsApi.get(id) });
export const useUoms = () => useQuery({ queryKey: ["uoms"], queryFn: itemsApi.uoms });
export const useCategories = () => useQuery({ queryKey: ["item-categories"], queryFn: itemsApi.categories });

export function useCreateItem() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (input: ItemInput) => itemsApi.create(input),
    onSuccess: () => { void qc.invalidateQueries({ queryKey: ["items"] }); enqueueSnackbar("Item created", { variant: "success" }); },
  });
}

export function useUpdateItem(id: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (input: ItemUpdateInput) => itemsApi.update(id, input),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["items"] });
      void qc.invalidateQueries({ queryKey: ["item", id] });
      enqueueSnackbar("Item saved", { variant: "success" });
    },
  });
}

export const useItemFactories = (itemId: string) => useQuery({ queryKey: ["item-factories", itemId], queryFn: () => itemsApi.factories(itemId) });

export function useSetItemFactory(itemId: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ factoryId, input }: { factoryId: string; input: ItemFactoryInput }) => itemsApi.setFactory(factoryId, itemId, input),
    onSuccess: () => { void qc.invalidateQueries({ queryKey: ["item-factories", itemId] }); enqueueSnackbar("Saved for the factory", { variant: "success" }); },
  });
}

export function useSetItemActive(itemId: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (active: boolean) => (active ? itemsApi.activate(itemId) : itemsApi.deactivate(itemId)),
    onSuccess: (_d, active) => {
      void qc.invalidateQueries({ queryKey: ["item", itemId] });
      void qc.invalidateQueries({ queryKey: ["items"] });
      enqueueSnackbar(active ? "Item activated" : "Item deactivated", { variant: "success" });
    },
  });
}
