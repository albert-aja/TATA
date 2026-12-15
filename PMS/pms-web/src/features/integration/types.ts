export interface IntegrationPartner {
  id: string;
  code: string;
  type: string;
  baseUrl: string | null;
  enabled: boolean;
  authMode: string | null;
  secretRef: string | null;
  supportedVersions: string | null;
  secretConfigured: boolean;
  version: number;
  createdAt: string;
}

export interface PartnerInput {
  code: string;
  type: string;
  baseUrl?: string;
  enabled: boolean;
  authMode?: string;
  secretRef?: string;
  supportedVersions?: string;
  version?: number;
}

export interface OutboxEventSummary {
  id: string;
  eventId: string;
  eventType: string;
  eventVersion: number;
  aggregateType: string;
  aggregateId: string;
  aggregateVersion: number;
  partnerId: string | null;
  partnerCode: string | null;
  status: "PENDING" | "SENT" | "FAILED" | "DEAD";
  attempts: number;
  nextAttemptAt: string;
  lastError: string | null;
  createdAt: string;
  sentAt: string | null;
}

export interface ShipmentReconciliation {
  id: string;
  shipmentId: string;
  shipmentNo: string | null;
  partnerId: string | null;
  partnerCode: string | null;
  externalReceiptId: string | null;
  externalReceiptNo: string | null;
  status: "AWAITING_RECEIPT" | "MATCHED" | "VARIANCE_OPEN" | "ENTITY_MISMATCH" | "RESOLVED";
  varianceSummaryJson: string;
  resolutionNote: string | null;
  resolvedBy: string | null;
  resolvedAt: string | null;
  lastEventId: string | null;
  updatedAt: string;
}
