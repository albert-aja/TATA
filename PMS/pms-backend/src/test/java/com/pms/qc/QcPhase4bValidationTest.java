package com.pms.qc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class QcPhase4bValidationTest {

    @Test
    void dispositionsAndRecallEnumsValidate() {
        assertThat(QcPhase4bValidation.normalizeDisposition("use_as_is")).isEqualTo("USE_AS_IS");
        assertThat(QcPhase4bValidation.normalizeDisposition("return_to_supplier")).isEqualTo("RETURN_TO_SUPPLIER");
        assertThatThrownBy(() -> QcPhase4bValidation.normalizeDisposition("IGNORE"))
                .isInstanceOf(BusinessRuleException.class);

        assertThat(QcPhase4bValidation.normalizeRecallSubjectType("pallet")).isEqualTo("PALLET");
        assertThatThrownBy(() -> QcPhase4bValidation.normalizeRecallSubjectType("ITEM"))
                .isInstanceOf(BusinessRuleException.class);

        assertThat(QcPhase4bValidation.normalizeFindingStatus("quarantined")).isEqualTo("QUARANTINED");
        assertThatThrownBy(() -> QcPhase4bValidation.normalizeFindingStatus("OPEN"))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void fourEyesAndReworkTransitionsEnforced() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        assertThatCode(() -> QcPhase4bValidation.requireDifferentActor(a, b, "approve")).doesNotThrowAnyException();
        assertThatThrownBy(() -> QcPhase4bValidation.requireDifferentActor(a, a, "approve"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("own submission");

        assertThatCode(() -> QcPhase4bValidation.requireReworkTransition("OPEN", "IN_PROGRESS")).doesNotThrowAnyException();
        assertThatCode(() -> QcPhase4bValidation.requireReworkTransition("IN_PROGRESS", "COMPLETED")).doesNotThrowAnyException();
        assertThatThrownBy(() -> QcPhase4bValidation.requireReworkTransition("OPEN", "COMPLETED"))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> QcPhase4bValidation.requireReworkTransition("COMPLETED", "CANCELLED"))
                .isInstanceOf(ConflictException.class);
    }
}
