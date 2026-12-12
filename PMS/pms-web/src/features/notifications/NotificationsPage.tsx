import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  Box, Button, Checkbox, Chip, FormControlLabel, Paper, Stack,
  Table, TableBody, TableCell, TableContainer, TableHead, TableRow, Typography,
} from "@mui/material";
import { notificationsApi } from "./api";

export default function NotificationsPage() {
  const qc = useQueryClient();
  const [unreadOnly, setUnreadOnly] = useState(false);

  const list = useQuery({
    queryKey: ["notifications", unreadOnly],
    queryFn: () => notificationsApi.list(unreadOnly ? { unreadOnly: true } : {}),
  });

  const refresh = () => {
    void qc.invalidateQueries({ queryKey: ["notifications"] });
  };

  const markOne = useMutation({
    mutationFn: (id: string) => notificationsApi.markRead(id),
    onSuccess: refresh,
  });

  const markAll = useMutation({
    mutationFn: () => notificationsApi.markAllRead(),
    onSuccess: refresh,
  });

  return (
    <Box>
      <Stack direction={{ xs: "column", sm: "row" }} spacing={2} sx={{ alignItems: { sm: "center" }, justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Notifications</Typography>
        <Stack direction="row" spacing={2} sx={{ alignItems: "center" }}>
          <FormControlLabel control={<Checkbox checked={unreadOnly} onChange={(e) => setUnreadOnly(e.target.checked)} />} label="Unread only" />
          <Button variant="outlined" disabled={markAll.isPending} onClick={() => markAll.mutate()}>
            Mark all read
          </Button>
        </Stack>
      </Stack>

      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Type</TableCell><TableCell>Title</TableCell><TableCell>Details</TableCell><TableCell>Received</TableCell><TableCell>Status</TableCell><TableCell align="right">Action</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(list.data ?? []).map((n) => (
              <TableRow key={n.id} sx={n.readAt ? undefined : { bgcolor: "action.hover" }}>
                <TableCell><Chip size="small" label={n.type} color={n.readAt ? "default" : "warning"} /></TableCell>
                <TableCell>{n.title}</TableCell>
                <TableCell>{n.body}</TableCell>
                <TableCell>{new Date(n.createdAt).toLocaleString()}</TableCell>
                <TableCell>{n.readAt ? "Read" : "Unread"}</TableCell>
                <TableCell align="right">
                  {!n.readAt && (
                    <Button size="small" onClick={() => markOne.mutate(n.id)}>
                      Mark read
                    </Button>
                  )}
                </TableCell>
              </TableRow>
            ))}
            {list.data?.length === 0 && <TableRow><TableCell colSpan={6}>No notifications.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>
    </Box>
  );
}
