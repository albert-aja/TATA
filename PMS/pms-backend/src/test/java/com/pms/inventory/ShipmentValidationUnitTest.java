package com.pms.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.platform.web.BusinessRuleException;
import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ShipmentValidationUnitTest {

    @Test
    void deriveTransferTypeRespectsLegalEntitiesAndExternalParties() {
        assertThat(ShipmentValidation.deriveTransferType("LE-CORP", null)).isEqualTo(TransferType.EXTERNAL_SALE);
        assertThat(ShipmentValidation.deriveTransferType("LE-CORP", "  ")).isEqualTo(TransferType.EXTERNAL_SALE);
        assertThat(ShipmentValidation.deriveTransferType("LE-CORP", "le-corp")).isEqualTo(TransferType.INTERNAL_SAME_ENTITY);
        assertThat(ShipmentValidation.deriveTransferType("LE-CORP", "LE-RETAIL")).isEqualTo(TransferType.INTERCOMPANY);
    }

    @Test
    void serialReconciliationRejectsCountMismatchDuplicatesAndFractions() {
        Set<String> seen = new HashSet<>();
        assertThat(ShipmentValidation.validateLineSerials(true, new BigDecimal("2.0000"), List.of("S1", "S2"), seen))
                .containsExactly("S1", "S2");

        assertThatThrownBy(() -> ShipmentValidation.validateLineSerials(true, BigDecimal.ONE, List.of("S2"), seen))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("multiple times");

        assertThatThrownBy(() -> ShipmentValidation.validateLineSerials(true, new BigDecimal("2"), List.of("S3"), new HashSet<>()))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Serial count");

        assertThatThrownBy(() -> ShipmentValidation.validateLineSerials(true, new BigDecimal("1.5"), List.of("S3"), new HashSet<>()))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("whole number");

        assertThatThrownBy(() -> ShipmentValidation.validateLineSerials(false, BigDecimal.ONE, List.of("S3"), new HashSet<>()))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void statusTransitionGuardEnforcesAllowedStates() {
        ShipmentValidation.requireStatus(ShipmentStatus.LOADED, EnumSet.of(ShipmentStatus.LOADED), "dispatch");
        assertThatThrownBy(() -> ShipmentValidation.requireStatus(
                ShipmentStatus.PICKED, EnumSet.of(ShipmentStatus.LOADED), "dispatch"))
                .isInstanceOf(BusinessRuleException.class);
    }
}
