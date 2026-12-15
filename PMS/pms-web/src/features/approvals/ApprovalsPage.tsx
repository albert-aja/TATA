import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  Alert, Box, Button, Checkbox, Chip, Dialog, DialogActions, DialogContent, DialogTitle,
  FormControlLabel, MenuItem, Paper, Stack, Tab, Table, TableBody, TableCell, TableContainer,
  TableHead, TableRow, Tabs, TextField, Typography,
} from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import { approvalPoliciesApi, approvalsApi } from "./api";
import type { ApprovalPolicy, ApprovalPolicyRequest, ApprovalRequestSummary } from "./api";

const DOC_TYPES = ["ADJUSTMENT", "PURCHASE_ORDER", "BOM_VERSION", "ROUTING_VERSION", "STOCK_COUNT"];
const STATUSES = ["PENDING", "APPROVED", "REJECTED", "CANCELLED", "SUPERSEDED"];
const MODES = ["SEQUENTIAL", "PARALLEL_ALL", "PARALLEL_ANY"] as const;
const SCOPE_RULES = ["DOCUMENT_LOCATION", "ORG", "NAMED"] as const;
const COND_OPS = ["eq", "ne", "gt", "gte", "lt", "lte"] as const;

export default function ApprovalsPage() {
  const qc = useQueryClient();
  const canManagePolicies = useAuthStore((s) => s.hasOrgWide("APPROVAL_POLICY_MANAGE"));
  const [tab, setTab] = useState(0);
  const [docTypeFilter, setDocTypeFilter] = useState("");
  const [statusFilter, setStatusFilter] = useState("");
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [actionMode, setActionMode] = useState<"approve" | "reject" | null>(null);
  const [noteInput, setNoteInput] = useState("");
  const [err, setErr] = useState<string | null>(null);

  // Policy draft builder state
  const [openPolicyDialog, setOpenPolicyDialog] = useState(false);
  const [policyDocType, setPolicyDocType] = useState("ADJUSTMENT");
  const [policyName, setPolicyName] = useState("");
  const [policyVersion, setPolicyVersion] = useState("2");
  const [allowSameApprover, setAllowSameApprover] = useState(false);
  const [stepName, setStepName] = useState("Operations Director Review");
  const [stepMode, setStepMode] = useState<"SEQUENTIAL" | "PARALLEL_ALL" | "PARALLEL_ANY">("SEQUENTIAL");
  const [stepPerm, setStepPerm] = useState("INV_ADJUST_APPROVE");
  const [stepScopeRule, setStepScopeRule] = useState<"DOCUMENT_LOCATION" | "ORG" | "NAMED">("DOCUMENT_LOCATION");
  const [minApprovals, setMinApprovals] = useState("1");
  const [condField, setCondField] = useState("");
  const [condOp, setCondOp] = useState<(typeof COND_OPS)[number]>("gt");
  const [condValue, setCondValue] = useState("");

  const inbox = useQuery({
    queryKey: ["approvals-inbox", docTypeFilter],
    queryFn: () => approvalsApi.inbox({ docType: docTypeFilter || undefined }),
    enabled: tab === 0,
  });

  const allRequests = useQuery({
    queryKey: ["approvals-all", docTypeFilter, statusFilter],
    queryFn: () => approvalsApi.list({
      docType: docTypeFilter || undefined,
      status: statusFilter || undefined,
    }),
    enabled: tab === 1,
  });

  const detail = useQuery({
    queryKey: ["approval-detail", selectedId],
    queryFn: () => approvalsApi.get(selectedId!),
    enabled: Boolean(selectedId),
  });

  const policies = useQuery({
    queryKey: ["approval-policies", docTypeFilter],
    queryFn: () => approvalPoliciesApi.list({ docType: docTypeFilter || undefined }),
    enabled: tab === 2 && canManagePolicies,
  });

  const refreshApprovals = () => {
    void qc.invalidateQueries({ queryKey: ["approvals-inbox"] });
    void qc.invalidateQueries({ queryKey: ["approvals-all"] });
    void qc.invalidateQueries({ queryKey: ["approval-detail", selectedId] });
  };

  const approveMut = useMutation({
    mutationFn: ({ id, note }: { id: string; note: string }) => approvalsApi.approve(id, note),
    onSuccess: () => {
      setErr(null);
      setActionMode(null);
      setNoteInput("");
      refreshApprovals();
    },
    onError: (e: unknown) => setErr(e instanceof Error ? e.message : "Failed to approve request"),
  });

  const rejectMut = useMutation({
    mutationFn: ({ id, reason }: { id: string; reason: string }) => approvalsApi.reject(id, reason),
    onSuccess: () => {
      setErr(null);
      setActionMode(null);
      setNoteInput("");
      refreshApprovals();
    },
    onError: (e: unknown) => setErr(e instanceof Error ? e.message : "Failed to reject request"),
  });

  const cancelMut = useMutation({
    mutationFn: (id: string) => approvalsApi.cancel(id),
    onSuccess: () => {
      setErr(null);
      refreshApprovals();
    },
    onError: (e: unknown) => setErr(e instanceof Error ? e.message : "Failed to cancel request"),
  });

  const createPolicyMut = useMutation({
    mutationFn: () => {
      const condition = condField.trim() && condValue.trim()
        ? {
          field: condField.trim(),
          op: condOp,
          value: Number.isNaN(Number(condValue)) ? condValue.trim() : Number(condValue),
        }
        : null;
      const req: ApprovalPolicyRequest = {
        docType: policyDocType,
        name: policyName.trim(),
        version: Number(policyVersion) || 1,
        scopeType: "ORG",
        scopeId: null,
        allowSameApprover,
        steps: [
          {
            stepNo: 1,
            name: stepName.trim(),
            mode: stepMode,
            approverPermission: stepPerm.trim() || null,
            approverScopeRule: stepScopeRule,
            minApprovals: Math.max(1, Number(minApprovals) || 1),
            condition,
          },
        ],
      };
      return approvalPoliciesApi.create(req);
    },
    onSuccess: () => {
      setErr(null);
      setOpenPolicyDialog(false);
      setPolicyName("");
      void qc.invalidateQueries({ queryKey: ["approval-policies"] });
    },
    onError: (e: unknown) => setErr(e instanceof Error ? e.message : "Failed to create policy"),
  });

  const activatePolicyMut = useMutation({
    mutationFn: (id: string) => approvalPoliciesApi.activate(id),
    onSuccess: () => {
      setErr(null);
      void qc.invalidateQueries({ queryKey: ["approval-policies"] });
    },
    onError: (e: unknown) => setErr(e instanceof Error ? e.message : "Failed to activate policy"),
  });

  const retirePolicyMut = useMutation({
    mutationFn: (id: string) => approvalPoliciesApi.retire(id),
    onSuccess: () => {
      setErr(null);
      void qc.invalidateQueries({ queryKey: ["approval-policies"] });
    },
    onError: (e: unknown) => setErr(e instanceof Error ? e.message : "Failed to retire policy"),
  });

  const rows: ApprovalRequestSummary[] = tab === 0 ? (inbox.data ?? []) : (allRequests.data ?? []);

  return (
    <Box>
      <Stack direction={{ xs: "column", sm: "row" }} spacing={2} sx={{ justifyContent: "space-between", alignItems: { sm: "center" }, mb: 2 }}>
        <Typography variant="h5">Approvals</Typography>
        <Stack direction="row" spacing={1}>
          <TextField
            select
            size="small"
            label="Document type"
            value={docTypeFilter}
            onChange={(e) => setDocTypeFilter(e.target.value)}
            sx={{ minWidth: 180 }}
          >
            <MenuItem value="">All types</MenuItem>
            {DOC_TYPES.map((d) => <MenuItem key={d} value={d}>{d}</MenuItem>)}
          </TextField>
          {tab === 1 && (
            <TextField
              select
              size="small"
              label="Status"
              value={statusFilter}
              onChange={(e) => setStatusFilter(e.target.value)}
              sx={{ minWidth: 150 }}
            >
              <MenuItem value="">All statuses</MenuItem>
              {STATUSES.map((s) => <MenuItem key={s} value={s}>{s}</MenuItem>)}
            </TextField>
          )}
          {tab === 2 && canManagePolicies && (
            <Button variant="contained" onClick={() => setOpenPolicyDialog(true)}>
              New policy
            </Button>
          )}
        </Stack>
      </Stack>

      {err && <Alert severity="error" sx={{ mb: 2 }} onClose={() => setErr(null)}>{err}</Alert>}

      <Tabs value={tab} onChange={(_, v) => setTab(v)} sx={{ mb: 2 }}>
        <Tab label={`Inbox (${inbox.data?.length ?? 0})`} />
        <Tab label="All requests" />
        {canManagePolicies && <Tab label="Policies" />}
      </Tabs>

      {tab < 2 ? (
        <Stack spacing={2}>
          <TableContainer component={Paper}>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>Document</TableCell>
                  <TableCell>Type</TableCell>
                  <TableCell>Current Step</TableCell>
                  <TableCell>Progress</TableCell>
                  <TableCell>Status</TableCell>
                  <TableCell>Requested</TableCell>
                  <TableCell align="right">Actions</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {rows.map((r) => (
                  <TableRow
                    key={r.id}
                    hover
                    selected={selectedId === r.id}
                    onClick={() => setSelectedId(r.id)}
                    sx={{ cursor: "pointer" }}
                  >
                    <TableCell>{r.docNo}</TableCell>
                    <TableCell><Chip size="small" label={r.docType} /></TableCell>
                    <TableCell>{r.activeStepName ?? `Step ${r.currentStepNo}`}</TableCell>
                    <TableCell>{r.minApprovals > 0 ? `${r.approvalsSoFar}/${r.minApprovals}` : "-"}</TableCell>
                    <TableCell>
                      <Chip
                        size="small"
                        label={r.status}
                        color={r.status === "APPROVED" ? "success" : r.status === "REJECTED" ? "error" : "warning"}
                      />
                    </TableCell>
                    <TableCell>{new Date(r.requestedAt).toLocaleString()}</TableCell>
                    <TableCell align="right" onClick={(e) => e.stopPropagation()}>
                      {tab === 0 && r.status === "PENDING" && (
                        <Stack direction="row" spacing={1} sx={{ justifyContent: "flex-end" }}>
                          <Button
                            size="small"
                            variant="contained"
                            color="success"
                            onClick={() => {
                              setSelectedId(r.id);
                              setActionMode("approve");
                              setNoteInput("");
                            }}
                          >
                            Approve
                          </Button>
                          <Button
                            size="small"
                            variant="outlined"
                            color="error"
                            onClick={() => {
                              setSelectedId(r.id);
                              setActionMode("reject");
                              setNoteInput("");
                            }}
                          >
                            Reject
                          </Button>
                        </Stack>
                      )}
                      {tab === 1 && r.status === "PENDING" && (
                        <Button size="small" color="inherit" onClick={() => cancelMut.mutate(r.id)}>
                          Cancel
                        </Button>
                      )}
                    </TableCell>
                  </TableRow>
                ))}
                {rows.length === 0 && (
                  <TableRow>
                    <TableCell colSpan={7}>
                      {tab === 0 ? "No approvals waiting for your action." : "No approval requests found."}
                    </TableCell>
                  </TableRow>
                )}
              </TableBody>
            </Table>
          </TableContainer>

          {detail.data && (
            <Paper sx={{ p: 2 }}>
              <Typography variant="h6" gutterBottom>
                {detail.data.docType} — {detail.data.docNo} (Policy v{detail.data.policyVersion})
              </Typography>
              <Typography variant="subtitle2" sx={{ mt: 1 }}>Steps</Typography>
              <Stack spacing={1} sx={{ my: 1 }}>
                {detail.data.steps.map((s) => (
                  <Stack key={s.id} direction="row" spacing={2} sx={{ alignItems: "center" }}>
                    <Chip size="small" label={`Step ${s.stepNo}`} />
                    <Typography variant="body2">{s.name} ({s.mode})</Typography>
                    <Chip size="small" label={s.status} variant="outlined" />
                  </Stack>
                ))}
              </Stack>
              <Typography variant="subtitle2" sx={{ mt: 2 }}>History</Typography>
              <Stack spacing={0.5} sx={{ mt: 0.5 }}>
                {detail.data.history.map((h) => (
                  <Typography key={h.id} variant="body2" color="text.secondary">
                    {new Date(h.at).toLocaleString()} — {h.event}{h.note ? `: ${h.note}` : ""}
                  </Typography>
                ))}
              </Stack>
            </Paper>
          )}
        </Stack>
      ) : (
        <TableContainer component={Paper}>
          <Table size="small">
            <TableHead>
              <TableRow>
                <TableCell>Doc Type</TableCell>
                <TableCell>Name</TableCell>
                <TableCell>Version</TableCell>
                <TableCell>Scope</TableCell>
                <TableCell>Steps</TableCell>
                <TableCell>Status</TableCell>
                <TableCell align="right">Actions</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {(policies.data ?? []).map((p: ApprovalPolicy) => (
                <TableRow key={p.id}>
                  <TableCell><Chip size="small" label={p.docType} /></TableCell>
                  <TableCell>{p.name}</TableCell>
                  <TableCell>v{p.version}</TableCell>
                  <TableCell>{p.scopeType}</TableCell>
                  <TableCell>{p.steps.map((s) => `${s.stepNo}. ${s.name}`).join(" -> ")}</TableCell>
                  <TableCell>
                    <Chip size="small" label={p.status} color={p.status === "ACTIVE" ? "success" : "default"} />
                  </TableCell>
                  <TableCell align="right">
                    {p.status === "DRAFT" && (
                      <Button size="small" variant="contained" onClick={() => activatePolicyMut.mutate(p.id)}>
                        Activate
                      </Button>
                    )}
                    {p.status === "ACTIVE" && (
                      <Button size="small" color="warning" onClick={() => retirePolicyMut.mutate(p.id)}>
                        Retire
                      </Button>
                    )}
                  </TableCell>
                </TableRow>
              ))}
              {policies.data?.length === 0 && (
                <TableRow><TableCell colSpan={7}>No approval policies configured.</TableCell></TableRow>
              )}
            </TableBody>
          </Table>
        </TableContainer>
      )}

      <Dialog open={actionMode !== null && selectedId !== null} onClose={() => setActionMode(null)} fullWidth maxWidth="sm">
        <DialogTitle>{actionMode === "approve" ? "Approve request" : "Reject request"}</DialogTitle>
        <DialogContent>
          <TextField
            autoFocus
            margin="dense"
            fullWidth
            multiline
            rows={3}
            label={actionMode === "approve" ? "Note (optional)" : "Rejection reason (required)"}
            value={noteInput}
            onChange={(e) => setNoteInput(e.target.value)}
          />
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setActionMode(null)}>Cancel</Button>
          {actionMode === "approve" ? (
            <Button
              variant="contained"
              color="success"
              disabled={!selectedId || approveMut.isPending}
              onClick={() => selectedId && approveMut.mutate({ id: selectedId, note: noteInput })}
            >
              Confirm approve
            </Button>
          ) : (
            <Button
              variant="contained"
              color="error"
              disabled={!selectedId || !noteInput.trim() || rejectMut.isPending}
              onClick={() => selectedId && rejectMut.mutate({ id: selectedId, reason: noteInput.trim() })}
            >
              Confirm reject
            </Button>
          )}
        </DialogActions>
      </Dialog>

      <Dialog open={openPolicyDialog} onClose={() => setOpenPolicyDialog(false)} fullWidth maxWidth="sm">
        <DialogTitle>New approval policy draft</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField select label="Document type" value={policyDocType} onChange={(e) => setPolicyDocType(e.target.value)}>
              {DOC_TYPES.map((d) => <MenuItem key={d} value={d}>{d}</MenuItem>)}
            </TextField>
            <TextField label="Policy name" value={policyName} onChange={(e) => setPolicyName(e.target.value)} />
            <TextField label="Version" type="number" value={policyVersion} onChange={(e) => setPolicyVersion(e.target.value)} />
            <FormControlLabel
              control={<Checkbox checked={allowSameApprover} onChange={(e) => setAllowSameApprover(e.target.checked)} />}
              label="Allow same approver across multiple steps"
            />
            <TextField label="Step 1 name" value={stepName} onChange={(e) => setStepName(e.target.value)} />
            <Stack direction="row" spacing={1}>
              <TextField select fullWidth label="Mode" value={stepMode} onChange={(e) => setStepMode(e.target.value as typeof stepMode)}>
                {MODES.map((m) => <MenuItem key={m} value={m}>{m}</MenuItem>)}
              </TextField>
              <TextField select fullWidth label="Scope rule" value={stepScopeRule} onChange={(e) => setStepScopeRule(e.target.value as typeof stepScopeRule)}>
                {SCOPE_RULES.map((r) => <MenuItem key={r} value={r}>{r}</MenuItem>)}
              </TextField>
            </Stack>
            <Stack direction="row" spacing={1}>
              <TextField fullWidth label="Approver permission" value={stepPerm} onChange={(e) => setStepPerm(e.target.value)} />
              <TextField fullWidth label="Min approvals" type="number" value={minApprovals} onChange={(e) => setMinApprovals(e.target.value)} />
            </Stack>
            <Stack direction="row" spacing={1}>
              <TextField fullWidth label="Condition metric (optional)" placeholder="qty_abs" value={condField} onChange={(e) => setCondField(e.target.value)} />
              <TextField select label="Op" value={condOp} onChange={(e) => setCondOp(e.target.value as typeof condOp)} sx={{ minWidth: 90 }}>
                {COND_OPS.map((op) => <MenuItem key={op} value={op}>{op}</MenuItem>)}
              </TextField>
              <TextField fullWidth label="Value" value={condValue} onChange={(e) => setCondValue(e.target.value)} />
            </Stack>
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setOpenPolicyDialog(false)}>Cancel</Button>
          <Button
            variant="contained"
            disabled={!policyName.trim() || !stepName.trim() || createPolicyMut.isPending}
            onClick={() => createPolicyMut.mutate()}
          >
            Create draft
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
