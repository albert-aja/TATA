import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import {
  Box, Chip, MenuItem, Paper, Stack, Table, TableBody, TableCell,
  TableContainer, TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import { orgApi } from "../org/api";
import { useVariances } from "./hooks";

export default function VarianceAnalyticsPage() {
  const [factoryId, setFactoryId] = useState("");
  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories });
  const report = useVariances({ factoryId: factoryId || undefined });

  const data = report.data;

  return (
    <Box>
      <Typography variant="h5" sx={{ mb: 2 }}>Production Variance Analytics</Typography>

      <Stack direction="row" spacing={2} sx={{ mb: 2 }}>
        <TextField select size="small" label="Factory" value={factoryId}
          onChange={(e) => setFactoryId(e.target.value)} sx={{ minWidth: 220 }}>
          <MenuItem value="">All factories</MenuItem>
          {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
        </TextField>
      </Stack>

      {data && (
        <Stack direction="row" spacing={2} sx={{ mb: 3, flexWrap: "wrap" }}>
          <Paper sx={{ p: 2, minWidth: 180 }}>
            <Typography variant="caption" color="text.secondary">Total standard</Typography>
            <Typography variant="h6">{data.totalStandardAmount.toLocaleString()} IDR</Typography>
          </Paper>
          <Paper sx={{ p: 2, minWidth: 180 }}>
            <Typography variant="caption" color="text.secondary">Total actual</Typography>
            <Typography variant="h6">{data.totalActualAmount.toLocaleString()} IDR</Typography>
          </Paper>
          <Paper sx={{ p: 2, minWidth: 180 }}>
            <Typography variant="caption" color="text.secondary">Net variance</Typography>
            <Typography variant="h6" color={data.totalVarianceAmount <= 0 ? "success.main" : "error.main"}>
              {data.totalVarianceAmount.toLocaleString()} IDR
            </Typography>
          </Paper>
        </Stack>
      )}

      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Element</TableCell>
              <TableCell>Variance type</TableCell>
              <TableCell align="right">Standard</TableCell>
              <TableCell align="right">Actual</TableCell>
              <TableCell align="right">Variance</TableCell>
              <TableCell>Outcome</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(data?.rows ?? []).map((v) => (
              <TableRow key={v.id}>
                <TableCell>{v.costElement}</TableCell>
                <TableCell>{v.varianceType}</TableCell>
                <TableCell align="right">{v.standardAmount.toLocaleString()}</TableCell>
                <TableCell align="right">{v.actualAmount.toLocaleString()}</TableCell>
                <TableCell align="right">{v.varianceAmount.toLocaleString()}</TableCell>
                <TableCell>
                  <Chip size="small" label={v.favourable ? "Favourable" : "Unfavourable"}
                    color={v.favourable ? "success" : "error"} />
                </TableCell>
              </TableRow>
            ))}
            {data?.rows.length === 0 && (
              <TableRow><TableCell colSpan={6}>No finalized variance rows yet.</TableCell></TableRow>
            )}
          </TableBody>
        </Table>
      </TableContainer>
    </Box>
  );
}
