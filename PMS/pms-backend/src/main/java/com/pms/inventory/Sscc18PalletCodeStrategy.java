package com.pms.inventory;

import java.util.UUID;

/** GS1 SSCC-18 pallet identifier strategy; requires an explicit 7..10 digit company prefix. */
class Sscc18PalletCodeStrategy implements PalletCodeStrategy {

    private final Sscc sscc;

    Sscc18PalletCodeStrategy(JdbcTemplateHolder holder, String companyPrefix) {
        this.sscc = new Sscc(holder.jdbc(), companyPrefix);
    }

    Sscc18PalletCodeStrategy(org.springframework.jdbc.core.JdbcTemplate jdbc, String companyPrefix) {
        this.sscc = new Sscc(jdbc, companyPrefix);
    }

    @Override
    public PalletCodeMode mode() {
        return PalletCodeMode.SSCC18;
    }

    @Override
    public String nextCode(UUID factoryId) {
        return sscc.next();
    }

    @Override
    public boolean isValid(String code) {
        return Sscc.isValid(code);
    }

    record JdbcTemplateHolder(org.springframework.jdbc.core.JdbcTemplate jdbc) { }
}
