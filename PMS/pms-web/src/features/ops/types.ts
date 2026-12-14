export interface OutboxMetrics {
  pendingCount: number;
  failedCount: number;
  deadCount: number;
  sentCount: number;
}

export interface JobRunEntry {
  id: string;
  jobName: string;
  instanceId: string;
  startedAt: string;
  finishedAt: string | null;
  status: "RUNNING" | "SUCCEEDED" | "SKIPPED" | "FAILED";
  itemsProcessed: number;
  errorMessage: string | null;
}

export interface OpsHealthSummary {
  overallStatus: "HEALTHY" | "DEGRADED" | "DOWN";
  databaseUp: boolean;
  flywayVersion: string | null;
  flywayDescription: string | null;
  storageWritable: boolean;
  storagePath: string;
  outbox: OutboxMetrics;
  recentJobs: JobRunEntry[];
  checkedAt: string;
}
