import { describe, expect, it } from "vitest";
import { isValidGtin } from "./gtin";

describe("isValidGtin (same vectors as the backend)", () => {
  it("accepts valid GTIN-8, 12, 13 and 14", () => {
    for (const g of ["96385074", "036000291452", "4006381333931", "14006381333938"]) expect(isValidGtin(g)).toBe(true);
  });
  it("rejects a wrong check digit", () => {
    expect(isValidGtin("96385075")).toBe(false);
    expect(isValidGtin("4006381333930")).toBe(false);
  });
  it("rejects letters, wrong lengths and empty input", () => {
    for (const g of ["4006381333A31", "123456789", "1234567", "123456789012345", ""]) expect(isValidGtin(g)).toBe(false);
  });
});
