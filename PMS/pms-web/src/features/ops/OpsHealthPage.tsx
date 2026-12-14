import {
  Alert, Box, Button, Chip, Paper, Stack, Table, TableBody, TableCell,
  TableContainer, TableHead, TableRow, Typography,
} from "@mui/material";
import { useOpsHealthSummary } from "./hooks";

function statusColor(status: string): "success" | "warning" | "error" | "default" {
  switch (status) {
    case "HEALTHY":
    case "SUCCEEDED":
      return "success";
    case "DEGRADED":
    case "SKIPPED":
      return "warning";
    case "DOWN":
    case "FAILED":
      return "error";
    default:
      return "default";
  }
}

export default function OpsHealthPage() {
  const health = useOpsHealthSummary();
  const data = health.data;

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Stack direction="row" spacing={1.5} sx={{ alignItems: "center" }}>
          <Typography variant="h5">System health</Typography>
          {data && <Chip size="small" color={statusColor(data.overallStatus)} label={data.overallStatus} />}
        </Stack>
        <Button variant="outlined" onClick={() => void health.refetch()} disabled={health.isFetching}>
          Refresh
        </Button>
      </Stack>

      {health.isError && <Alert severity="error" sx={{ mb: 2 }}>Failed to load system health summary.</Alert>}

      {data && (
        <>
          <Stack direction="row" spacing={2} sx={{ mb: 3, flexWrap: "wrap" }}>
            <Paper variant="outlined" sx={{ p: 2, minWidth: 180 }}>
              <Typography variant="caption" color="text.secondary">Database</Typography>
              <Typography variant="h6">{data.databaseUp ? "UP" : "DOWN"}</Typography>
              <Typography variant="body2" color="text.secondary">
                Flyway {data.flywayVersion ? `V${data.flywayVersion}` : "–"}
              </Typography>
            </Paper>
            <Paper variant="outlined" sx={{ p: 2, minWidth: 200 }}>
              <Typography variant="caption" color="text.secondary">Attachment storage</Typography>
              <Typography variant="h6">{data.storageWritable ? "Writable" : "Not writable"}</Typography>
              <Typography variant="body2" color="text.secondary">{data.storagePath}</Typography>
            </Paper>
            <Paper variant="outlined" sx={{ p: 2, minWidth: 220 }}>
              <Typography variant="caption" color="text.secondary">Integration outbox</Typography>
              <Typography variant="h6">Dead: {data.outbox.deadCount}</Typography>
              <Typography variant="body2" color="text.secondary">
                Pending: {data.outbox.pendingCount} · Failed: {data.outbox.failedCount} · Sent: {data.outbox.sentCount}
              </Typography>
            </Paper>
          </Stack>

          <Typography variant="h6" sx={{ mb: 1 }}>Recent background job runs</Typography>
          <TableContainer component={Paper}>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>Job</TableCell>
                  <TableCell>Instance</TableCell>
                  <TableCell>Started</TableCell>
                  <TableCell align="right">Items</TableCell>
                  <TableCell>Status</TableCell>
                  <TableCell>Error</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {data.recentJobs.map((j) => (
                  <TableRow key={j.id}>
                    <TableCell>{j.jobName}</TableCell>
                    <TableCell>{j.instanceId}</TableCell>
                    <TableCell>{new Date(j.startedAt).toISOString()}</TableCell>
                    <TableCell align="right">{j.itemsProcessed}</TableCell>
                    <TableCell><Chip size="small" color={statusColor(j.status)} label={j.status} /></TableCell>
                    <TableCell>{j.errorMessage ?? "–"}</TableCell>
                  </TableRow>
                ))}
                {data.recentJobs.length === 0 && (
                  <TableRow><TableCell colSpan={6}>No job runs recorded yet.</TableCell></TableRow>
                )}
              </TableBody>
            </Table>
          </TableContainer>
        </>
      )}
    </Box>
  );
}
