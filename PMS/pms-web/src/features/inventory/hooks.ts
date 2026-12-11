import { useQuery } from "@tanstack/react-query";
import { inventoryApi } from "./api";
import type { LedgerParams, StockParams } from "./types";

export const useStock = (params: StockParams) => useQuery({ queryKey: ["stock", params], queryFn: () => inventoryApi.stock(params) });
export const useLedger = (params: LedgerParams) => useQuery({ queryKey: ["ledger", params], queryFn: () => inventoryApi.ledger(params) });
