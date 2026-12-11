import { useQuery } from "@tanstack/react-query";
import { Card, CardContent, Grid, List, ListItem, ListItemText, Typography } from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import { homeApi } from "./api";

export default function HomePage() {
  const profile = useAuthStore((s) => s.profile);
  const canSeeOrg = useAuthStore((s) => s.hasPermission("ORG_VIEW"));
  const factories = useQuery({ queryKey: ["home", "factories"], queryFn: homeApi.factories, enabled: canSeeOrg });
  const warehouses = useQuery({ queryKey: ["home", "warehouses"], queryFn: homeApi.warehouses, enabled: canSeeOrg });
  const grants = profile?.grants ?? [];

  return (
    <>
      <Typography variant="h5" gutterBottom>Welcome{profile ? `, ${profile.fullName}` : ""}</Typography>
      <Grid container spacing={2} sx={{ mb: 3 }}>
        <Grid size={{ xs: 12, md: 4 }}>
          <Card><CardContent>
            <Typography color="text.secondary">Factories you can see</Typography>
            <Typography variant="h4" data-testid="factory-count">{factories.data?.length ?? "–"}</Typography>
          </CardContent></Card>
        </Grid>
        <Grid size={{ xs: 12, md: 4 }}>
          <Card><CardContent>
            <Typography color="text.secondary">Warehouses you can see</Typography>
            <Typography variant="h4" data-testid="warehouse-count">{warehouses.data?.length ?? "–"}</Typography>
          </CardContent></Card>
        </Grid>
        <Grid size={{ xs: 12, md: 4 }}>
          <Card><CardContent>
            <Typography color="text.secondary">Your access</Typography>
            {grants.length === 0 ? (
              <Typography>You have no active access. Ask an administrator for a role.</Typography>
            ) : (
              <List dense>
                {grants.map((g, i) => (
                  <ListItem key={i} disableGutters>
                    <ListItemText primary={g.roleCode} secondary={g.scopeType === "ORG" ? "Whole organization" : `${g.scopeType}: ${g.scopeName ?? g.scopeId}`} />
                  </ListItem>
                ))}
              </List>
            )}
          </CardContent></Card>
        </Grid>
      </Grid>
    </>
  );
}
