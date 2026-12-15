package com.pms.inventory;

import com.pms.platform.scope.FactoryDirectory;
import java.time.Clock;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Default internal pallet identifier generator: {@code PAL-<FACTORY>-<yyMM>-<seq>} (max 30 chars).
 * Requires no external GS1 company prefix (doc 13 §1 H-1).
 */
class InternalPalletCodeStrategy implements PalletCodeStrategy {

    private static final DateTimeFormatter YY_MM = DateTimeFormatter.ofPattern("yyMM");

    private final JdbcTemplate jdbc;
    private final FactoryDirectory factories;
    private final Clock clock;

    InternalPalletCodeStrategy(JdbcTemplate jdbc, FactoryDirectory factories, Clock clock) {
        this.jdbc = jdbc;
        this.factories = factories;
        this.clock = clock;
    }

    @Override
    public PalletCodeMode mode() {
        return PalletCodeMode.INTERNAL;
    }

    @Override
    public String nextCode(UUID factoryId) {
        FactoryDirectory.FactoryRef ref = factoryId == null ? null : factories.find(factoryId).orElse(null);
        String rawFac = ref != null && ref.code() != null ? ref.code() : "FAC";
        String fac = rawFac.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        if (fac.isEmpty()) {
            fac = "FAC";
        }
        if (fac.length() > 10) {
            fac = fac.substring(0, 10);
        }
        ZoneId zone = ref != null && ref.timezone() != null && !ref.timezone().isBlank()
                ? ZoneId.of(ref.timezone())
                : ZoneOffset.UTC;
        String ym = YY_MM.format(clock.instant().atZone(zone));
        long seq = jdbc.queryForObject("select nextval('inv.pallet_internal_seq')", Long.class);
        return "PAL-" + fac + "-" + ym + "-" + String.format("%06d", seq);
    }

    @Override
    public boolean isValid(String code) {
        return code != null && code.length() <= 30 && code.matches("PAL-[A-Z0-9]{1,10}-\\d{4}-\\d{6,}");
    }
}
