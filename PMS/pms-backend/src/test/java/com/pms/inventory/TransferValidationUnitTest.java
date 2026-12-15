package com.pms.inventory;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.platform.web.BusinessRuleException;
import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TransferValidationUnitTest {

    @Test
    void enforcesSameFactoryDifferentLocationPositiveQtyAndDraftStatus() {
        UUID f1 = UUID.randomUUID();
        UUID f2 = UUID.randomUUID();
        TransferValidation.requireSameFactory(f1, f1);
        assertThatThrownBy(() -> TransferValidation.requireSameFactory(f1, f2))
                .isInstanceOf(BusinessRuleException.class);

        UUID w1 = UUID.randomUUID();
        UUID w2 = UUID.randomUUID();
        UUID b1 = UUID.randomUUID();
        UUID b2 = UUID.randomUUID();
        TransferValidation.requireDifferentLocation(w1, w1, b1, b2, 1);
        TransferValidation.requireDifferentLocation(w1, w2, b1, b1, 1);
        assertThatThrownBy(() -> TransferValidation.requireDifferentLocation(w1, w1, b1, b1, 1))
                .isInstanceOf(BusinessRuleException.class);

        TransferValidation.requirePositiveQty(BigDecimal.ONE, 1);
        assertThatThrownBy(() -> TransferValidation.requirePositiveQty(BigDecimal.ZERO, 1))
                .isInstanceOf(BusinessRuleException.class);

        TransferValidation.requireStatus("DRAFT", Set.of("DRAFT"), "post");
        assertThatThrownBy(() -> TransferValidation.requireStatus("POSTED", Set.of("DRAFT"), "post"))
                .isInstanceOf(BusinessRuleException.class);
    }
}
