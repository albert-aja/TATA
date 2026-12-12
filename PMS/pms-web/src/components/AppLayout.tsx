import { useEffect, useState } from "react";
import { NavLink, Outlet } from "react-router-dom";
import {
  AppBar, Badge, Box, Divider, Drawer, IconButton, List, ListItemButton, ListItemText, ListSubheader, Menu, MenuItem, Toolbar, Typography,
} from "@mui/material";
import AccountCircleIcon from "@mui/icons-material/AccountCircle";
import Brightness4Icon from "@mui/icons-material/Brightness4";
import NotificationsIcon from "@mui/icons-material/Notifications";
import { notificationsApi } from "../features/notifications/api";
import { visibleNav } from "../lib/navigation";
import { supabase } from "../lib/supabaseClient";
import { useAuthStore } from "../store/authStore";
import { useThemeStore } from "../store/themeStore";

const DRAWER_WIDTH = 240;

export default function AppLayout() {
  const profile = useAuthStore((s) => s.profile);
  const hasPermission = useAuthStore((s) => s.hasPermission);
  const hasOrgWide = useAuthStore((s) => s.hasOrgWide);
  const clear = useAuthStore((s) => s.clear);
  const toggleTheme = useThemeStore((s) => s.toggle);
  const [anchor, setAnchor] = useState<HTMLElement | null>(null);
  const [unread, setUnread] = useState(0);
  const canViewNotif = hasPermission("NOTIF_VIEW");
  const groups = visibleNav(hasPermission, hasOrgWide);

  useEffect(() => {
    if (!canViewNotif) return;
    let cancelled = false;
    void notificationsApi.unreadCount()
      .then((count) => {
        if (!cancelled) setUnread(count);
      })
      .catch(() => {});
    return () => {
      cancelled = true;
    };
  }, [canViewNotif]);

  const logout = async () => {
    setAnchor(null);
    await supabase.auth.signOut();
    clear();
  };

  return (
    <Box sx={{ display: "flex", minHeight: "100vh" }}>
      <AppBar position="fixed" sx={{ zIndex: (t) => t.zIndex.drawer + 1 }}>
        <Toolbar>
          <Typography variant="h6" sx={{ flexGrow: 1 }}>Production Management</Typography>
          <Typography variant="body2" sx={{ mr: 1 }}>{profile?.fullName}</Typography>
          {canViewNotif && (
            <IconButton component={NavLink} to="/notifications" color="inherit" aria-label="Notifications">
              <Badge badgeContent={unread} color="error">
                <NotificationsIcon />
              </Badge>
            </IconButton>
          )}
          <IconButton color="inherit" aria-label="Toggle theme" onClick={toggleTheme}><Brightness4Icon /></IconButton>
          <IconButton color="inherit" aria-label="Account menu" onClick={(e) => setAnchor(e.currentTarget)}><AccountCircleIcon /></IconButton>
          <Menu anchorEl={anchor} open={Boolean(anchor)} onClose={() => setAnchor(null)}>
            <MenuItem onClick={logout}>Log out</MenuItem>
          </Menu>
        </Toolbar>
      </AppBar>
      <Drawer variant="permanent" sx={{ width: DRAWER_WIDTH, "& .MuiDrawer-paper": { width: DRAWER_WIDTH, boxSizing: "border-box" } }}>
        <Toolbar />
        {groups.map((g, idx) => (
          <Box key={g.label}>
            {idx > 0 && <Divider />}
            <List dense subheader={g.label === "Home" ? undefined : <ListSubheader>{g.label}</ListSubheader>}>
              {g.items.map((i) => (
                <ListItemButton key={i.path} component={NavLink} to={i.path} end={i.path === "/"}>
                  <ListItemText primary={i.label} />
                </ListItemButton>
              ))}
            </List>
          </Box>
        ))}
      </Drawer>
      <Box component="main" sx={{ flexGrow: 1, p: 3 }}>
        <Toolbar />
        <Outlet />
      </Box>
    </Box>
  );
}
