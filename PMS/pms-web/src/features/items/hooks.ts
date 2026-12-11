import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { enqueueSnackbar } from "notistack";
import { itemsApi } from "./api";
import type { ItemInput, ItemListParams, ItemUpdateInput } from "./types";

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
