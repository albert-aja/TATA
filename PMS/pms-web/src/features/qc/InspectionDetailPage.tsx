import { useRef, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link as RouterLink, useParams } from "react-router-dom";
import {
  Alert, Box, Button, Checkbox, Chip, FormControlLabel, Link, MenuItem, Paper, Stack,
  Table, TableBody, TableCell, TableContainer, TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import PageSkeleton from "../../components/PageSkeleton";
import { useAuthStore } from "../../store/authStore";
import { qcApi } from "./api";
import { inspectionStatusColor, severityColor } from "./statusColor";
import type { InspectionResultUpsertItem, QcResultValue, QcSeverity } from "./types";

const errorMsg = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "The action failed";

export default function InspectionDetailPage() {
  const { id = "" } = useParams();
  const qc = useQueryClient();
  const canInspect = useAuthStore((s) => s.hasPermission("QC_INSPECT"));
  const canOverride = useAuthStore((s) => s.hasPermission("QC_OVERRIDE"));

  const detail = useQuery({ queryKey: ["qc-inspection", id], queryFn: () => qcApi.inspection(id) });
  const defectCodes = useQuery({ queryKey: ["qc-defect-codes-active"], queryFn: () => qcApi.defectCodes(true), enabled: canInspect });

  const [drafts, setDrafts] = useState<Record<string, { valueNumeric: string; valueText: string; result: string; note: string }>>({});
  const [defectCodeId, setDefectCodeId] = useState("");
  const [defectQty, setDefectQty] = useState("1");
  const [defectSeverity, setDefectSeverity] = useState<QcSeverity | "">("");
  const [defectNote, setDefectNote] = useState("");

  const [outcome, setOutcome] = useState<"PASSED" | "FAILED" | "CONDITIONAL">("PASSED");
  const [decisionNote, setDecisionNote] = useState("");
  const [keepQuarantined, setKeepQuarantined] = useState(false);
  const [banner, setBanner] = useState<string | null>(null);
  const completeKey = useRef(crypto.randomUUID());
  const defectKey = useRef(crypto.randomUUID());

  const draftOf = (c: { checklistItemId: string; valueNumeric: number | null; valueText: string | null; result: QcResultValue | null; note: string | null }) =>
    drafts[c.checklistItemId] ?? {
      valueNumeric: c.valueNumeric !== null && c.valueNumeric !== undefined ? String(c.valueNumeric) : "",
      valueText: c.valueText ?? "",
      result: c.result ?? "",
      note: c.note ?? "",
    };

  const refresh = () => void qc.invalidateQueries({ queryKey: ["qc-inspection", id] });

  const saveResults = useMutation({
    mutationFn: () => {
      const payload: InspectionResultUpsertItem[] = [];
      for (const c of detail.data?.checklist ?? []) {
        const d = draftOf(c);
        if (!d.result && !d.valueNumeric && !d.valueText) continue;
        payload.push({
          checklistItemId: c.checklistItemId,
          valueNumeric: d.valueNumeric !== "" ? Number(d.valueNumeric) : undefined,
          valueText: d.valueText.trim() || undefined,
          result: (d.result || undefined) as QcResultValue | undefined,
          note: d.note.trim() || undefined,
        });
      }
      return qcApi.upsertResults(id, payload);
    },
    onSuccess: () => {
      setBanner(null);
      refresh();
    },
    onError: (e) => setBanner(errorMsg(e)),
  });

  const addDefect = useMutation({
    mutationFn: () =>
      qcApi.addDefect(id, {
        defectCodeId: defectCodeId || defectCodes.data?.[0]?.id || "",
        qty: Number(defectQty),
        severity: defectSeverity || undefined,
        note: defectNote.trim() || undefined,
      }, defectKey.current),
    onSuccess: () => {
      defectKey.current = crypto.randomUUID();
      setBanner(null);
      setDefectNote("");
      refresh();
    },
    onError: (e) => setBanner(errorMsg(e)),
  });

  const uploadPhoto = useMutation({
    mutationFn: (file: File) => qcApi.uploadAttachment(id, file),
    onSuccess: () => {
      setBanner(null);
      refresh();
    },
    onError: (e) => setBanner(errorMsg(e)),
  });

  const complete = useMutation({
    mutationFn: () =>
      qcApi.completeInspection(id, {
        outcome,
        decisionNote: decisionNote.trim() || undefined,
        keepQuarantined: outcome === "FAILED" ? keepQuarantined : undefined,
      }, completeKey.current),
    onSuccess: () => {
      completeKey.current = crypto.randomUUID();
      setBanner(null);
      refresh();
    },
    onError: (e) => setBanner(errorMsg(e)),
  });

  const openAttachment = async (attId: string, fileName: string) => {
    try {
      const blob = await qcApi.downloadAttachment(attId);
      const url = URL.createObjectURL(blob);
      const a = document.createElement("a");
      a.href = url;
      a.download = fileName;
      a.click();
      URL.revokeObjectURL(url);
    } catch (e) {
      setBanner(errorMsg(e));
    }
  };

  if (detail.isLoading) return <PageSkeleton />;
  if (detail.isError || !detail.data) {
    return (
      <Box>
        <Alert severity="warning">Inspection not found or inaccessible.</Alert>
        <Link component={RouterLink} to="/quality/inspections">Back to inspections</Link>
      </Box>
    );
  }

  const d = detail.data;
  const editable = canInspect && d.status === "OPEN";

  return (
    <Box>
      <Link component={RouterLink} to="/quality/inspections">← QC inspections</Link>
      <Stack direction="row" spacing={1.5} sx={{ alignItems: "center", mt: 1, mb: 1 }}>
        <Typography variant="h5">{d.no}</Typography>
        <Chip color={inspectionStatusColor(d.status)} label={d.status} />
        <Chip variant="outlined" label={d.inspectionType} />
        {d.lotNo && <Chip variant="outlined" label={`Lot ${d.lotNo}${d.lotStatus ? ` (${d.lotStatus})` : ""}`} />}
      </Stack>
      <Typography color="text.secondary" sx={{ mb: 2 }}>
        Item: {d.itemCode} – {d.itemName} · Plan: {d.planCode} v{d.planVersion} · Subject: {d.subjectType}
        {d.decisionNote ? ` · Note: ${d.decisionNote}` : ""}
      </Typography>

      {banner && <Alert severity="error" sx={{ mb: 2 }}>{banner}</Alert>}

      <Paper sx={{ p: 2, mb: 2 }}>
        <Stack direction="row" sx={{ justifyContent: "space-between", alignItems: "center", mb: 1 }}>
          <Typography variant="h6">Checklist</Typography>
          {editable && (
            <Button variant="contained" size="small" disabled={saveResults.isPending} onClick={() => saveResults.mutate()}>
              Save results
            </Button>
          )}
        </Stack>
        <TableContainer>
          <Table size="small">
            <TableHead>
              <TableRow>
                <TableCell>#</TableCell><TableCell>Check</TableCell><TableCell>Spec</TableCell>
                <TableCell>Reading</TableCell><TableCell>Result</TableCell><TableCell>Note</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {d.checklist.map((c) => {
                const draft = draftOf(c);
                const spec = c.checkType === "NUMERIC"
                  ? `${c.specMin ?? "–"} .. ${c.specMax ?? "–"} ${c.uom ?? ""}`
                  : c.checkType;
                return (
                  <TableRow key={c.checklistItemId}>
                    <TableCell>{c.seq}</TableCell>
                    <TableCell>
                      {c.description}
                      {c.critical && <Chip size="small" color="error" label="Critical" sx={{ ml: 1 }} />}
                    </TableCell>
                    <TableCell>{spec}</TableCell>
                    <TableCell>
                      {c.checkType === "NUMERIC" ? (
                        <TextField type="number" size="small" disabled={!editable} value={draft.valueNumeric} sx={{ width: 110 }}
                          slotProps={{ htmlInput: { "aria-label": `Reading ${c.seq}` } }}
                          onChange={(e) => setDrafts((m) => ({ ...m, [c.checklistItemId]: { ...draft, valueNumeric: e.target.value } }))} />
                      ) : (
                        <TextField size="small" disabled={!editable} value={draft.valueText} placeholder="Value"
                          slotProps={{ htmlInput: { "aria-label": `Reading ${c.seq}` } }}
                          onChange={(e) => setDrafts((m) => ({ ...m, [c.checklistItemId]: { ...draft, valueText: e.target.value } }))} />
                      )}
                    </TableCell>
                    <TableCell>
                      <TextField select size="small" disabled={!editable} value={draft.result} sx={{ minWidth: 100 }}
                        onChange={(e) => setDrafts((m) => ({ ...m, [c.checklistItemId]: { ...draft, result: e.target.value } }))}>
                        <MenuItem value="">–</MenuItem>
                        <MenuItem value="PASS">PASS</MenuItem>
                        <MenuItem value="FAIL">FAIL</MenuItem>
                        <MenuItem value="NA">NA</MenuItem>
                      </TextField>
                    </TableCell>
                    <TableCell>
                      <TextField size="small" disabled={!editable} value={draft.note}
                        onChange={(e) => setDrafts((m) => ({ ...m, [c.checklistItemId]: { ...draft, note: e.target.value } }))} />
                    </TableCell>
                  </TableRow>
                );
              })}
            </TableBody>
          </Table>
        </TableContainer>
      </Paper>

      <Paper sx={{ p: 2, mb: 2 }}>
        <Typography variant="h6" sx={{ mb: 1 }}>Defects</Typography>
        {editable && (
          <Stack direction={{ xs: "column", sm: "row" }} spacing={1.5} sx={{ mb: 2 }}>
            <TextField select size="small" label="Defect code" value={defectCodeId || defectCodes.data?.[0]?.id || ""} sx={{ minWidth: 200 }}
              onChange={(e) => setDefectCodeId(e.target.value)}>
              {(defectCodes.data ?? []).map((dc) => <MenuItem key={dc.id} value={dc.id}>{dc.code} – {dc.name}</MenuItem>)}
            </TextField>
            <TextField label="Qty" type="number" size="small" sx={{ width: 90 }} value={defectQty}
              onChange={(e) => setDefectQty(e.target.value)} />
            <TextField select size="small" label="Severity" value={defectSeverity} sx={{ minWidth: 130 }}
              onChange={(e) => setDefectSeverity(e.target.value as QcSeverity | "")}>
              <MenuItem value="">Default</MenuItem>
              <MenuItem value="MINOR">MINOR</MenuItem>
              <MenuItem value="MAJOR">MAJOR</MenuItem>
              <MenuItem value="CRITICAL">CRITICAL</MenuItem>
            </TextField>
            <TextField label="Note" size="small" fullWidth value={defectNote} onChange={(e) => setDefectNote(e.target.value)} />
            <Button variant="outlined" disabled={addDefect.isPending} onClick={() => addDefect.mutate()}>Log defect</Button>
          </Stack>
        )}
        <Table size="small">
          <TableHead><TableRow><TableCell>Code</TableCell><TableCell>Defect</TableCell><TableCell>Qty</TableCell><TableCell>Severity</TableCell><TableCell>Note</TableCell></TableRow></TableHead>
          <TableBody>
            {d.defects.map((df) => (
              <TableRow key={df.id}>
                <TableCell>{df.defectCode}</TableCell>
                <TableCell>{df.defectName}</TableCell>
                <TableCell>{df.qty}</TableCell>
                <TableCell><Chip size="small" color={severityColor(df.severity)} label={df.severity} /></TableCell>
                <TableCell>{df.note ?? "–"}</TableCell>
              </TableRow>
            ))}
            {d.defects.length === 0 && <TableRow><TableCell colSpan={5}>No defects recorded.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </Paper>

      <Paper sx={{ p: 2, mb: 2 }}>
        <Stack direction="row" sx={{ justifyContent: "space-between", alignItems: "center", mb: 1 }}>
          <Typography variant="h6">Attachments</Typography>
          {editable && (
            <Button component="label" variant="outlined" size="small" disabled={uploadPhoto.isPending}>
              Upload photo / PDF
              <input type="file" hidden accept="image/jpeg,image/png,image/webp,application/pdf"
                onChange={(e) => {
                  const file = e.target.files?.[0];
                  if (file) uploadPhoto.mutate(file);
                }} />
            </Button>
          )}
        </Stack>
        {d.attachments.length === 0 ? (
          <Typography color="text.secondary" variant="body2">No attachments uploaded.</Typography>
        ) : (
          <Stack spacing={1}>
            {d.attachments.map((a) => (
              <Stack key={a.id} direction="row" spacing={1} sx={{ alignItems: "center" }}>
                <Button size="small" onClick={() => void openAttachment(a.id, a.fileName)}>{a.fileName}</Button>
                <Typography variant="caption" color="text.secondary">({Math.ceil(a.sizeBytes / 1024)} KB · {a.contentType})</Typography>
              </Stack>
            ))}
          </Stack>
        )}
      </Paper>

      {editable && (
        <Paper sx={{ p: 2 }}>
          <Typography variant="h6" sx={{ mb: 1.5 }}>Complete inspection</Typography>
          <Stack spacing={2}>
            <Stack direction={{ xs: "column", sm: "row" }} spacing={2} sx={{ alignItems: "center" }}>
              <TextField select label="Outcome" size="small" value={outcome} sx={{ minWidth: 180 }}
                onChange={(e) => setOutcome(e.target.value as "PASSED" | "FAILED" | "CONDITIONAL")}>
                <MenuItem value="PASSED">PASSED</MenuItem>
                <MenuItem value="FAILED">FAILED</MenuItem>
                {canOverride && <MenuItem value="CONDITIONAL">CONDITIONAL (override)</MenuItem>}
              </TextField>
              <TextField label="Decision note" size="small" fullWidth value={decisionNote} onChange={(e) => setDecisionNote(e.target.value)} />
            </Stack>
            {outcome === "FAILED" && d.lotId && (
              <FormControlLabel label="Keep lot in QUARANTINE instead of REJECTED"
                control={<Checkbox checked={keepQuarantined} onChange={(e) => setKeepQuarantined(e.target.checked)} />} />
            )}
            <Button variant="contained" color={outcome === "FAILED" ? "error" : "primary"}
              disabled={complete.isPending} onClick={() => complete.mutate()} sx={{ alignSelf: "flex-start" }}>
              Complete inspection
            </Button>
          </Stack>
        </Paper>
      )}
    </Box>
  );
}
