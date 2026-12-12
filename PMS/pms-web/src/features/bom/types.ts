export type BomVersionStatus = "DRAFT" | "IN_REVIEW" | "APPROVED" | "SUPERSEDED" | "RETIRED";
export type IssueMethod = "MANUAL" | "BACKFLUSH";

export interface BomSummary {
  id: string; itemId: string; itemCode: string; itemName: string; status: string;
  currentVersionNo: number | null; openVersionNo: number | null; openVersionStatus: BomVersionStatus | null;
}
export interface BomVersionSummary {
  id: string; versionNo: number; status: BomVersionStatus; createdBy: string; createdAt: string; decidedAt: string | null; changeNote: string | null;
}
export interface Bom {
  id: string; itemId: string; itemCode: string; itemName: string; status: string; currentVersionId: string | null; currentVersionNo: number | null;
  versions: BomVersionSummary[];
}
export interface BomLine {
  lineNo: number; componentItemId: string; componentCode: string; componentName: string; qtyPerBase: number; uom: string; scrapPct: number;
  issueMethod: IssueMethod; optional: boolean; note: string | null;
}
export interface BomVersion {
  id: string; bomId: string; versionNo: number; status: BomVersionStatus; baseQty: number; baseUom: string; yieldPct: number; changeNote: string | null;
  createdBy: string; submittedBy: string | null; approvedBy: string | null; decidedAt: string | null; decisionNote: string | null; version: number; lines: BomLine[];
}
export interface BomLineInput {
  componentItemId: string; qtyPerBase: number; uom: string; scrapPct?: number; issueMethod?: IssueMethod; optional?: boolean; note?: string;
}
export interface BomContentInput { baseQty: number; baseUom: string; yieldPct?: number; changeNote?: string; lines: BomLineInput[]; version?: number }
export interface ChangedLine { componentItemId: string; componentCode: string; before: BomLine; after: BomLine }
export interface BomDiff { fromVersionNo: number; toVersionNo: number; headerChanged: boolean; added: BomLine[]; removed: BomLine[]; changed: ChangedLine[] }
export interface BomListParams { q?: string }
