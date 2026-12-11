import { Box, CircularProgress } from "@mui/material";

export default function PageSkeleton() {
  return (
    <Box sx={{ display: "flex", justifyContent: "center", p: 6 }}>
      <CircularProgress />
    </Box>
  );
}
