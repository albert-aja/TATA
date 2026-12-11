/** GS1 GTIN check: 8, 12, 13 or 14 digits with a valid mod-10 check digit (mirrors the backend). */
export function isValidGtin(gtin: string): boolean {
  const n = gtin.length;
  if (n !== 8 && n !== 12 && n !== 13 && n !== 14) return false;
  if (!/^\d+$/.test(gtin)) return false;
  let sum = 0;
  for (let i = 0; i < n - 1; i++) {
    const posFromRight = n - 1 - i;
    sum += Number(gtin[i]) * (posFromRight % 2 === 1 ? 3 : 1);
  }
  const check = (10 - (sum % 10)) % 10;
  return check === Number(gtin[n - 1]);
}
