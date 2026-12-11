package com.pms.item;

/** GS1 GTIN validation: 8, 12, 13 or 14 digits with a valid mod-10 check digit. */
public final class Gtin {

    private Gtin() { }

    public static boolean isValid(String gtin) {
        if (gtin == null) return false;
        int n = gtin.length();
        if (n != 8 && n != 12 && n != 13 && n != 14) return false;
        int sum = 0;
        for (int i = 0; i < n; i++) {
            char c = gtin.charAt(i);
            if (c < '0' || c > '9') return false;
            if (i < n - 1) {
                int posFromRight = n - 1 - i;          // 1 = digit next to the check digit
                sum += (c - '0') * (posFromRight % 2 == 1 ? 3 : 1);
            }
        }
        int check = (10 - (sum % 10)) % 10;
        return check == gtin.charAt(n - 1) - '0';
    }
}
