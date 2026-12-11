import { apiClient } from "../../lib/apiClient";
import type {
  Category, Conversion, Item, ItemFactoryInput, ItemFactoryRow, ItemInput, ItemListParams, ItemUpdateInput, Uom,
} from "./types";

export const itemsApi = {
  list: (params: ItemListParams = {}) => apiClient.get<Item[]>("/api/v1/items", { params }).then((r) => r.data),
  get: (id: string) => apiClient.get<Item>(`/api/v1/items/${id}`).then((r) => r.data),
  create: (input: ItemInput) => apiClient.post<Item>("/api/v1/items", input).then((r) => r.data),
  update: (id: string, input: ItemUpdateInput) => apiClient.put<Item>(`/api/v1/items/${id}`, input).then((r) => r.data),
  deactivate: (id: string) => apiClient.post<Item>(`/api/v1/items/${id}/deactivate`).then((r) => r.data),
  activate: (id: string) => apiClient.post<Item>(`/api/v1/items/${id}/activate`).then((r) => r.data),
  factories: (itemId: string) => apiClient.get<ItemFactoryRow[]>(`/api/v1/items/${itemId}/factories`).then((r) => r.data),
  setFactory: (factoryId: string, itemId: string, input: ItemFactoryInput) =>
    apiClient.put<ItemFactoryRow>(`/api/v1/factories/${factoryId}/items/${itemId}`, input).then((r) => r.data),

  uoms: () => apiClient.get<Uom[]>("/api/v1/uoms").then((r) => r.data),
  createUom: (input: Uom) => apiClient.post<Uom>("/api/v1/uoms", input).then((r) => r.data),
  conversions: (itemId?: string) =>
    apiClient.get<Conversion[]>("/api/v1/uom-conversions", { params: itemId ? { itemId } : {} }).then((r) => r.data),
  createConversion: (input: { itemId?: string; fromUom: string; toUom: string; factor: number }) =>
    apiClient.post<Conversion>("/api/v1/uom-conversions", input).then((r) => r.data),

  categories: () => apiClient.get<Category[]>("/api/v1/item-categories").then((r) => r.data),
  createCategory: (input: { code: string; name: string; parentId?: string | null }) =>
    apiClient.post<Category>("/api/v1/item-categories", input).then((r) => r.data),
  updateCategory: (id: string, input: { name: string; parentId: string | null; active: boolean; version: number }) =>
    apiClient.put<Category>(`/api/v1/item-categories/${id}`, input).then((r) => r.data),
};
