package com.pms.qc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.platform.web.BusinessRuleException;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class QcValidationTest {

    @Test
    void numericSpecBoundariesAreInclusive() {
        BigDecimal min = new BigDecimal("9.5000");
        BigDecimal max = new BigDecimal("10.5000");
        assertThat(QcValidation.isWithinSpec(new BigDecimal("9.50"), min, max)).isTrue();
        assertThat(QcValidation.isWithinSpec(new BigDecimal("10.5"), min, max)).isTrue();
        assertThat(QcValidation.isWithinSpec(new BigDecimal("10.0"), min, max)).isTrue();
        assertThat(QcValidation.isWithinSpec(new BigDecimal("9.4999"), min, max)).isFalse();
        assertThat(QcValidation.isWithinSpec(new BigDecimal("10.5001"), min, max)).isFalse();
        assertThat(QcValidation.isWithinSpec(null, min, max)).isFalse();
    }

    @Test
    void numericChecklistAutoComputesAndRejectsOutOfSpecPass() {
        BigDecimal min = new BigDecimal("10.0");
        BigDecimal max = new BigDecimal("12.0");

        assertThat(QcValidation.resolveChecklistResult("NUMERIC", min, max, new BigDecimal("11.0"), null, null))
                .isEqualTo("PASS");
        assertThat(QcValidation.resolveChecklistResult("NUMERIC", min, max, new BigDecimal("12.5"), null, null))
                .isEqualTo("FAIL");
        assertThat(QcValidation.resolveChecklistResult("NUMERIC", min, max, null, null, "NA"))
                .isEqualTo("NA");
        assertThatThrownBy(() -> QcValidation.resolveChecklistResult("NUMERIC", min, max, new BigDecimal("12.5"), null, "PASS"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("outside specification bounds");
    }

    @Test
    void criticalFailureBlocksPassedOutcome() {
        assertThat(QcValidation.validateOutcome("passed", false)).isEqualTo("PASSED");
        assertThat(QcValidation.validateOutcome("failed", true)).isEqualTo("FAILED");
        assertThat(QcValidation.validateOutcome("conditional", true)).isEqualTo("CONDITIONAL");

        assertThatThrownBy(() -> QcValidation.validateOutcome("PASSED", true))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("critical");
    }

    @Test
    void attachmentTypeSizeAndFilenameSanitization() {
        assertThat(QcValidation.validateAttachmentTypeAndSize("image/png; charset=utf-8", 1024)).isEqualTo("image/png");
        assertThat(QcValidation.validateAttachmentTypeAndSize("application/pdf", QcValidation.MAX_ATTACHMENT_BYTES))
                .isEqualTo("application/pdf");

        assertThatThrownBy(() -> QcValidation.validateAttachmentTypeAndSize("text/plain", 100))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> QcValidation.validateAttachmentTypeAndSize("image/jpeg", QcValidation.MAX_ATTACHMENT_BYTES + 1))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> QcValidation.validateAttachmentTypeAndSize("image/jpeg", 0))
                .isInstanceOf(BusinessRuleException.class);

        assertThat(QcValidation.sanitizeFileName("..\\..\\evil photo (1).jpg")).isEqualTo("evil_photo__1_.jpg");
        assertThat(QcValidation.sanitizeFileName("..")).isEqualTo("attachment");
    }
}
