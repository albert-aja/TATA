package com.pms.procurement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.inventory.InventoryClass;
import com.pms.platform.web.BusinessRuleException;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SupplierReturnValidationTest {

    @Test
    void dispositionsInventoryClassesAndFourEyesValidate() {
        assertThat(SupplierReturnValidation.normalizeDisposition(null)).isEqualTo("RETURN");
        assertThat(SupplierReturnValidation.normalizeDisposition("credit_only")).isEqualTo("CREDIT_ONLY");
        assertThatThrownBy(() -> SupplierReturnValidation.normalizeDisposition("SCRAP"))
                .isInstanceOf(BusinessRuleException.class);

        assertThat(SupplierReturnValidation.normalizeInventoryClass(null)).isEqualTo(InventoryClass.RAW);
        assertThat(SupplierReturnValidation.normalizeInventoryClass("rejected")).isEqualTo(InventoryClass.REJECTED);
        assertThatThrownBy(() -> SupplierReturnValidation.normalizeInventoryClass("FG"))
                .isInstanceOf(BusinessRuleException.class);

        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        assertThatCode(() -> SupplierReturnValidation.requireDifferentActor(a, b, "approve")).doesNotThrowAnyException();
        assertThatThrownBy(() -> SupplierReturnValidation.requireDifferentActor(a, a, "approve"))
                .isInstanceOf(BusinessRuleException.class);
    }
}
