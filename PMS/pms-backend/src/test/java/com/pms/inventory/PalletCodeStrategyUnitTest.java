package com.pms.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.scope.FactoryDirectory.FactoryRef;
import com.pms.platform.web.BusinessRuleException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class PalletCodeStrategyUnitTest {

    private static final Instant NOW = Instant.parse("2026-12-15T14:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void defaultsToInternalStrategyWithoutRequiringGs1Prefix() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        FactoryDirectory factories = mock(FactoryDirectory.class);
        UUID factoryId = UUID.randomUUID();
        when(factories.find(factoryId)).thenReturn(Optional.of(
                new FactoryRef(factoryId, "FAC-01", "Asia/Jakarta", UUID.randomUUID(), "TATA")));
        when(jdbc.queryForObject("select nextval('inv.pallet_internal_seq')", Long.class)).thenReturn(1L, 42L);

        PalletCodeStrategyConfig config = new PalletCodeStrategyConfig();
        PalletCodeStrategy strategy = config.palletCodeStrategy(jdbc, factories, CLOCK, "INTERNAL", "");

        assertThat(strategy.mode()).isEqualTo(PalletCodeMode.INTERNAL);
        String c1 = strategy.nextCode(factoryId);
        String c2 = strategy.nextCode(factoryId);
        assertThat(c1).isEqualTo("PAL-FAC01-2612-000001");
        assertThat(c2).isEqualTo("PAL-FAC01-2612-000042");
        assertThat(c1.length()).isLessThanOrEqualTo(30);
        assertThat(strategy.isValid(c1)).isTrue();
        assertThat(Sscc.isValid(c1)).isFalse();
    }

    @Test
    void sscc18StrategyFailsFastWhenCompanyPrefixIsMissingOrInvalid() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        FactoryDirectory factories = mock(FactoryDirectory.class);
        PalletCodeStrategyConfig config = new PalletCodeStrategyConfig();

        for (String badPrefix : new String[]{null, "", "   ", "123456", "12345678901", "061414A"}) {
            assertThatThrownBy(() -> config.palletCodeStrategy(jdbc, factories, CLOCK, "SSCC18", badPrefix))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("pms.sscc.company-prefix");
        }

        assertThatThrownBy(() -> config.palletCodeStrategy(jdbc, factories, CLOCK, "BOGUS", ""))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("pms.pallet.code-strategy");
    }

    @Test
    void sscc18StrategyWithConfiguredPrefixGeneratesValidMod10Codes() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        FactoryDirectory factories = mock(FactoryDirectory.class);
        when(jdbc.queryForObject("select nextval('inv.sscc_seq')", Long.class)).thenReturn(1L);

        PalletCodeStrategyConfig config = new PalletCodeStrategyConfig();
        PalletCodeStrategy strategy = config.palletCodeStrategy(jdbc, factories, CLOCK, "SSCC18", "8991234");

        assertThat(strategy.mode()).isEqualTo(PalletCodeMode.SSCC18);
        String code = strategy.nextCode(UUID.randomUUID());
        assertThat(code).hasSize(18).startsWith("08991234");
        assertThat(strategy.isValid(code)).isTrue();

        int tampered = ((code.charAt(17) - '0') + 1) % 10;
        assertThat(strategy.isValid(code.substring(0, 17) + tampered)).isFalse();
    }

    @Test
    void labelFormatResolutionPreservesLegacySsccAndDefaultsInternal() {
        assertThat(PalletService.resolveLabelFormat("PAL-FAC01-2612-000001", null)).isEqualTo("INTERNAL");
        assertThat(PalletService.resolveLabelFormat("000000000000000000", null)).isEqualTo("SSCC");
        assertThat(PalletService.resolveLabelFormat("000000000000000000", "INTERNAL")).isEqualTo("INTERNAL");

        assertThatThrownBy(() -> PalletService.resolveLabelFormat("PAL-FAC01-2612-000001", "SSCC"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("SSCC");
    }
}
