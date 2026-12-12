package com.pms.inventory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Generates SSCC-18 pallet codes: extension digit 0 + GS1 company prefix + serial reference (to 17 digits) + GS1 mod-10 check digit. */
@Component
class Sscc {

    private final JdbcTemplate jdbc;
    private final String prefix;

    Sscc(JdbcTemplate jdbc, @Value("${pms.sscc.company-prefix:0614141}") String prefix) {
        if (!prefix.matches("\\d{7,10}")) {
            throw new IllegalStateException("pms.sscc.company-prefix must be 7 to 10 digits");
        }
        this.jdbc = jdbc;
        this.prefix = prefix;
    }

    /** Next unique code; the sequence is gap-tolerant and safe under concurrency. */
    String next() {
        long serial = jdbc.queryForObject("select nextval('inv.sscc_seq')", Long.class);
        int width = 16 - prefix.length();
        String ref = String.valueOf(serial);
        if (ref.length() > width) {
            throw new IllegalStateException("SSCC serial reference space exhausted for this company prefix");
        }
        String body = "0" + prefix + "0".repeat(width - ref.length()) + ref;
        return body + checkDigit(body);
    }

    /** GS1 mod-10: from the right, weights 3,1,3,1…; (10 − sum mod 10) mod 10. */
    static int checkDigit(String digits) {
        int sum = 0;
        for (int i = digits.length() - 1, w = 3; i >= 0; i--, w = 4 - w) {
            sum += (digits.charAt(i) - '0') * w;
        }
        return (10 - sum % 10) % 10;
    }

    static boolean isValid(String code) {
        return code != null && code.matches("\\d{18}") && checkDigit(code.substring(0, 17)) == code.charAt(17) - '0';
    }
}
