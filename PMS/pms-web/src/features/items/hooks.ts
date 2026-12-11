import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { enqueueSnackbar } from "notistack";
import { itemsApi } from "./api";
import type { Uom, ItemFactoryInput, ItemInput, ItemListParams, ItemUpdateInput } from "./types";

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

export const useConversions = () => useQuery({ queryKey: ["conversions"], queryFn: () => itemsApi.conversions() });

function useInvalidating<T, R>(fn: (v: T) => Promise<R>, keys: string[], message: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: fn,
    onSuccess: () => { keys.forEach((k) => void qc.invalidateQueries({ queryKey: [k] })); enqueueSnackbar(message, { variant: "success" }); },
  });
}

export const useCreateUom = () => useInvalidating((input: Uom) => itemsApi.createUom(input), ["uoms"], "Unit created");
export const useCreateConversion = () =>
  useInvalidating((input: { itemId?: string; fromUom: string; toUom: string; factor: number }) => itemsApi.createConversion(input), ["conversions"], "Conversion created");
export const useCreateCategory = () =>
  useInvalidating((input: { code: string; name: string; parentId?: string | null }) => itemsApi.createCategory(input), ["item-categories"], "Category created");
export const useUpdateCategory = () =>
  useInvalidating((v: { id: string; name: string; parentId: string | null; active: boolean; version: number }) =>
    itemsApi.updateCategory(v.id, { name: v.name, parentId: v.parentId, active: v.active, version: v.version }), ["item-categories"], "Category saved");
