import { Box } from "@mui/material";
import { useTheme } from "@mui/material/styles";

const NAVY = "#152b43";
const CARAMEL = "#bc6c4a";

/** TATA brand symbol. Navy on light, white on dark; caramel accent stays. */
export default function BrandLogo({ size = 40 }: { size?: number }) {
  const dark = useTheme().palette.mode === "dark";
  const main = dark ? "#ffffff" : NAVY;
  return (
    <Box component="svg" viewBox="0 0 5 5" role="img" aria-label="TATA" sx={{ width: size, height: size, flexShrink: 0 }}>
      <path fill={main} d="M0 0h2v1H1v1H0zM3 0h2v2H4V1H2zM1 2h1v2h1l-1 1H0V3h1z" />
      <path fill={CARAMEL} d="M3 2h1l1 1v2H3z" />
    </Box>
  );
}
