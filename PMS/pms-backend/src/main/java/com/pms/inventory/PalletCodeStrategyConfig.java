package com.pms.inventory;

import com.pms.platform.scope.FactoryDirectory;
import java.time.Clock;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/** Selects and validates the configured {@link PalletCodeStrategy} at startup. */
@Configuration
class PalletCodeStrategyConfig {

    @Bean
    PalletCodeStrategy palletCodeStrategy(
            JdbcTemplate jdbc,
            FactoryDirectory factories,
            Clock clock,
            @Value("${pms.pallet.code-strategy:INTERNAL}") String rawStrategy,
            @Value("${pms.sscc.company-prefix:}") String companyPrefix) {
        String normalized = rawStrategy == null ? "INTERNAL" : rawStrategy.trim().toUpperCase(Locale.ROOT);
        PalletCodeMode mode;
        try {
            mode = PalletCodeMode.valueOf(normalized);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(
                    "Invalid pms.pallet.code-strategy '" + rawStrategy + "'; expected INTERNAL or SSCC18", e);
        }
        return switch (mode) {
            case INTERNAL -> new InternalPalletCodeStrategy(jdbc, factories, clock);
            case SSCC18 -> new Sscc18PalletCodeStrategy(jdbc, companyPrefix);
        };
    }
}
