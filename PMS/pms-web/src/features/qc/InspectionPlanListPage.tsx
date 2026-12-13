import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  Alert, Box, Button, Checkbox, Chip, Dialog, DialogActions, DialogContent, DialogTitle,
  FormControlLabel, MenuItem, Paper, Stack, Tab, Table, TableBody, TableCell, TableContainer,
  TableHead, TableRow, Tabs, TextField, Typography,
} from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import { itemsApi } from "../items/api";
import { qcApi } from "./api";
import { planStatusColor, severityColor } from "./statusColor";
import type { ChecklistItemInput, QcCheckType, QcPlanStatus, QcPlanType, QcSeverity } from "./types";

const errorMsg = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "The action failed";

export default function InspectionPlanListPage() {
  const canManage = useAuthStore((s) => s.hasOrgWide("QC_PLAN_MANAGE"));
  const qc = useQueryClient();
  const [tab, setTab] = useState(0);
  const [appliesTo, setAppliesTo] = useState<QcPlanType | "">("");
  const [status, setStatus] = useState<QcPlanStatus | "">("");
  const [banner, setBanner] = useState<string | null>(null);

  // Plan dialog state
  const [planOpen, setPlanOpen] = useState(false);
  const [code, setCode] = useState("");
  const [name, setName] = useState("");
  const [planType, setPlanType] = useState<QcPlanType>("INCOMING");
  const [itemId, setItemId] = useState("");
  const [categoryId, setCategoryId] = useState("");
  const [description, setDescription] = useState("");
  const [checklist, setChecklist] = useState<ChecklistItemInput[]>([
    { seq: 1, description: "", checkType: "PASS_FAIL", critical: false, required: true },
  ]);

  // Defect code dialog state
  const [dcOpen, setDcOpen] = useState(false);
  const [dcCode, setDcCode] = useState("");
  const [dcName, setDcName] = useState("");
  const [dcCategory, setDcCategory] = useState("VISUAL");
  const [dcSeverity, setDcSeverity] = useState<QcSeverity>("MAJOR");

  const plans = useQuery({
    queryKey: ["qc-plans", appliesTo, status],
    queryFn: () => qcApi.plans({ appliesTo: appliesTo || undefined, status: status || undefined }),
  });
  const defectCodes = useQuery({ queryKey: ["qc-defect-codes"], queryFn: () => qcApi.defectCodes() });
  const items = useQuery({ queryKey: ["items-for-qc"], queryFn: () => itemsApi.list({ status: "ACTIVE" }), enabled: planOpen });
  const categories = useQuery({ queryKey: ["cats-for-qc"], queryFn: () => itemsApi.categories(), enabled: planOpen });

  const refresh = () => {
    void qc.invalidateQueries({ queryKey: ["qc-plans"] });
    void qc.invalidateQueries({ queryKey: ["qc-defect-codes"] });
  };

  const createPlan = useMutation({
    mutationFn: () =>
      qcApi.createPlan({
        code: code.trim(),
        name: name.trim(),
        appliesTo: planType,
        itemId: itemId || undefined,
        categoryId: categoryId || undefined,
        description: description.trim() || undefined,
        checklistItems: checklist.map((c) => ({ ...c, description: c.description.trim() })),
      }),
    onSuccess: () => {
      setBanner(null);
      setPlanOpen(false);
      setCode("");
      setName("");
      setItemId("");
      setCategoryId("");
      setDescription("");
      setChecklist([{ seq: 1, description: "", checkType: "PASS_FAIL", critical: false, required: true }]);
      refresh();
    },
    onError: (e) => setBanner(errorMsg(e)),
  });

  const planAction = useMutation({
    mutationFn: (p: { kind: "activate" | "archive" | "version"; id: string }) =>
      p.kind === "activate" ? qcApi.activatePlan(p.id) : p.kind === "archive" ? qcApi.archivePlan(p.id) : qcApi.newPlanVersion(p.id),
    onSuccess: () => {
      setBanner(null);
      refresh();
    },
    onError: (e) => setBanner(errorMsg(e)),
  });

  const createDc = useMutation({
    mutationFn: () => qcApi.createDefectCode({ code: dcCode.trim(), name: dcName.trim(), category: dcCategory.trim(), defaultSeverity: dcSeverity }),
    onSuccess: () => {
      setBanner(null);
      setDcOpen(false);
      setDcCode("");
      setDcName("");
      refresh();
    },
    onError: (e) => setBanner(errorMsg(e)),
  });

  const toggleDc = useMutation({
    mutationFn: (d: { id: string; name: string; category: string; defaultSeverity: QcSeverity; active: boolean }) =>
      qcApi.updateDefectCode(d.id, { name: d.name, category: d.category, defaultSeverity: d.defaultSeverity, active: !d.active }),
    onSuccess: refresh,
    onError: (e) => setBanner(errorMsg(e)),
  });

  const addChecklistRow = () =>
    setChecklist((prev) => [
      ...prev,
      { seq: (prev[prev.length - 1]?.seq ?? 0) + 1, description: "", checkType: "PASS_FAIL", critical: false, required: true },
    ]);

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">QC plans & defect codes</Typography>
        {canManage && tab === 0 && <Button variant="contained" onClick={() => setPlanOpen(true)}>New plan</Button>}
        {canManage && tab === 1 && <Button variant="contained" onClick={() => setDcOpen(true)}>New defect code</Button>}
      </Stack>

      {banner && <Alert severity="error" sx={{ mb: 2 }}>{banner}</Alert>}

      <Tabs value={tab} onChange={(_, v: number) => setTab(v)} sx={{ mb: 2 }}>
        <Tab label="Inspection plans" />
        <Tab label="Defect codes" />
      </Tabs>

      {tab === 0 && (
        <>
          <Stack direction={{ xs: "column", md: "row" }} spacing={2} sx={{ mb: 2 }}>
            <TextField select size="small" label="Applies to" value={appliesTo} sx={{ minWidth: 180 }}
              onChange={(e) => setAppliesTo(e.target.value as QcPlanType | "")}>
              <MenuItem value="">All types</MenuItem>
              <MenuItem value="INCOMING">Incoming</MenuItem>
              <MenuItem value="IN_PROCESS">In-process</MenuItem>
              <MenuItem value="FINAL">Final</MenuItem>
            </TextField>
            <TextField select size="small" label="Status" value={status} sx={{ minWidth: 160 }}
              onChange={(e) => setStatus(e.target.value as QcPlanStatus | "")}>
              <MenuItem value="">All statuses</MenuItem>
              <MenuItem value="DRAFT">Draft</MenuItem>
              <MenuItem value="ACTIVE">Active</MenuItem>
              <MenuItem value="ARCHIVED">Archived</MenuItem>
            </TextField>
          </Stack>
          <TableContainer component={Paper}>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>Code</TableCell><TableCell>Name</TableCell><TableCell>Type</TableCell>
                  <TableCell>Target</TableCell><TableCell>Ver</TableCell><TableCell>Checks</TableCell>
                  <TableCell>Status</TableCell><TableCell align="right">Actions</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {(plans.data ?? []).map((p) => (
                  <TableRow key={p.id} hover>
                    <TableCell>{p.code}</TableCell>
                    <TableCell>{p.name}</TableCell>
                    <TableCell>{p.appliesTo}</TableCell>
                    <TableCell>{p.itemCode ? `Item ${p.itemCode}` : p.categoryCode ? `Category ${p.categoryCode}` : "–"}</TableCell>
                    <TableCell>v{p.planVersion}</TableCell>
                    <TableCell>{p.itemCount}</TableCell>
                    <TableCell><Chip size="small" color={planStatusColor(p.status)} label={p.status} /></TableCell>
                    <TableCell align="right">
                      {canManage && p.status === "DRAFT" && (
                        <Button size="small" onClick={() => planAction.mutate({ kind: "activate", id: p.id })}>Activate</Button>
                      )}
                      {canManage && p.status === "ACTIVE" && (
                        <>
                          <Button size="small" onClick={() => planAction.mutate({ kind: "version", id: p.id })}>New version</Button>
                          <Button size="small" color="inherit" onClick={() => planAction.mutate({ kind: "archive", id: p.id })}>Archive</Button>
                        </>
                      )}
                    </TableCell>
                  </TableRow>
                ))}
                {plans.data?.length === 0 && <TableRow><TableCell colSpan={8}>No inspection plans found.</TableCell></TableRow>}
              </TableBody>
            </Table>
          </TableContainer>
        </>
      )}

      {tab === 1 && (
        <TableContainer component={Paper}>
          <Table size="small">
            <TableHead>
              <TableRow>
                <TableCell>Code</TableCell><TableCell>Name</TableCell><TableCell>Category</TableCell>
                <TableCell>Default severity</TableCell><TableCell>Status</TableCell><TableCell align="right">Actions</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {(defectCodes.data ?? []).map((d) => (
                <TableRow key={d.id} hover>
                  <TableCell>{d.code}</TableCell>
                  <TableCell>{d.name}</TableCell>
                  <TableCell>{d.category}</TableCell>
                  <TableCell><Chip size="small" color={severityColor(d.defaultSeverity)} label={d.defaultSeverity} /></TableCell>
                  <TableCell>{d.active ? "Active" : "Inactive"}</TableCell>
                  <TableCell align="right">
                    {canManage && (
                      <Button size="small" onClick={() => toggleDc.mutate(d)}>
                        {d.active ? "Deactivate" : "Activate"}
                      </Button>
                    )}
                  </TableCell>
                </TableRow>
              ))}
              {defectCodes.data?.length === 0 && <TableRow><TableCell colSpan={6}>No defect codes found.</TableCell></TableRow>}
            </TableBody>
          </Table>
        </TableContainer>
      )}

      <Dialog open={planOpen} onClose={() => setPlanOpen(false)} maxWidth="md" fullWidth>
        <DialogTitle>New inspection plan</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <Stack direction={{ xs: "column", sm: "row" }} spacing={2}>
              <TextField label="Code" size="small" value={code} onChange={(e) => setCode(e.target.value)} required fullWidth />
              <TextField label="Name" size="small" value={name} onChange={(e) => setName(e.target.value)} required fullWidth />
              <TextField select label="Applies to" size="small" value={planType} sx={{ minWidth: 160 }}
                onChange={(e) => setPlanType(e.target.value as QcPlanType)}>
                <MenuItem value="INCOMING">INCOMING</MenuItem>
                <MenuItem value="IN_PROCESS">IN_PROCESS</MenuItem>
                <MenuItem value="FINAL">FINAL</MenuItem>
              </TextField>
            </Stack>
            <Stack direction={{ xs: "column", sm: "row" }} spacing={2}>
              <TextField select label="Item (optional if category set)" size="small" value={itemId} fullWidth
                onChange={(e) => setItemId(e.target.value)}>
                <MenuItem value="">None</MenuItem>
                {(items.data ?? []).map((i) => <MenuItem key={i.id} value={i.id}>{i.code} – {i.name}</MenuItem>)}
              </TextField>
              <TextField select label="Category (optional if item set)" size="small" value={categoryId} fullWidth
                onChange={(e) => setCategoryId(e.target.value)}>
                <MenuItem value="">None</MenuItem>
                {(categories.data ?? []).map((c) => <MenuItem key={c.id} value={c.id}>{c.code} – {c.name}</MenuItem>)}
              </TextField>
            </Stack>
            <TextField label="Description" size="small" value={description} onChange={(e) => setDescription(e.target.value)} />
            <Typography variant="subtitle2">Checklist items</Typography>
            {checklist.map((row, idx) => (
              <Stack key={idx} direction={{ xs: "column", sm: "row" }} spacing={1} sx={{ alignItems: "center" }}>
                <TextField label="Seq" type="number" size="small" sx={{ width: 80 }} value={row.seq}
                  onChange={(e) => setChecklist((l) => l.map((r, i) => i === idx ? { ...r, seq: Number(e.target.value) } : r))} />
                <TextField label="Check description" size="small" fullWidth value={row.description}
                  onChange={(e) => setChecklist((l) => l.map((r, i) => i === idx ? { ...r, description: e.target.value } : r))} />
                <TextField select label="Type" size="small" sx={{ minWidth: 130 }} value={row.checkType}
                  onChange={(e) => setChecklist((l) => l.map((r, i) => i === idx ? { ...r, checkType: e.target.value as QcCheckType } : r))}>
                  <MenuItem value="PASS_FAIL">PASS_FAIL</MenuItem>
                  <MenuItem value="NUMERIC">NUMERIC</MenuItem>
                  <MenuItem value="TEXT">TEXT</MenuItem>
                  <MenuItem value="PHOTO">PHOTO</MenuItem>
                </TextField>
                {row.checkType === "NUMERIC" && (
                  <>
                    <TextField label="Min" type="number" size="small" sx={{ width: 90 }} value={row.specMin ?? ""}
                      onChange={(e) => setChecklist((l) => l.map((r, i) => i === idx ? { ...r, specMin: e.target.value === "" ? null : Number(e.target.value) } : r))} />
                    <TextField label="Max" type="number" size="small" sx={{ width: 90 }} value={row.specMax ?? ""}
                      onChange={(e) => setChecklist((l) => l.map((r, i) => i === idx ? { ...r, specMax: e.target.value === "" ? null : Number(e.target.value) } : r))} />
                  </>
                )}
                <FormControlLabel label="Critical" control={
                  <Checkbox checked={row.critical} onChange={(e) => setChecklist((l) => l.map((r, i) => i === idx ? { ...r, critical: e.target.checked } : r))} />
                } />
              </Stack>
            ))}
            <Button size="small" onClick={addChecklistRow} sx={{ alignSelf: "flex-start" }}>+ Add check</Button>
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setPlanOpen(false)}>Cancel</Button>
          <Button variant="contained" disabled={createPlan.isPending || !code.trim() || !name.trim() || (!itemId && !categoryId)}
            onClick={() => createPlan.mutate()}>Save draft</Button>
        </DialogActions>
      </Dialog>

      <Dialog open={dcOpen} onClose={() => setDcOpen(false)} maxWidth="sm" fullWidth>
        <DialogTitle>New defect code</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField label="Code" size="small" value={dcCode} onChange={(e) => setDcCode(e.target.value)} required />
            <TextField label="Name" size="small" value={dcName} onChange={(e) => setDcName(e.target.value)} required />
            <TextField label="Category" size="small" value={dcCategory} onChange={(e) => setDcCategory(e.target.value)} required />
            <TextField select label="Default severity" size="small" value={dcSeverity}
              onChange={(e) => setDcSeverity(e.target.value as QcSeverity)}>
              <MenuItem value="MINOR">MINOR</MenuItem>
              <MenuItem value="MAJOR">MAJOR</MenuItem>
              <MenuItem value="CRITICAL">CRITICAL</MenuItem>
            </TextField>
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setDcOpen(false)}>Cancel</Button>
          <Button variant="contained" disabled={createDc.isPending || !dcCode.trim() || !dcName.trim()}
            onClick={() => createDc.mutate()}>Create</Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
