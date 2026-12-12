package com.pms.procurement;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

record SupplierRequest(@NotBlank @Size(max = 30) @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._-]*", message = "letters, digits, . _ - only") String code,
                       @NotBlank @Size(max = 150) String name, @Size(max = 200) String contact, @Size(max = 100) String paymentTerms) { }

record SupplierUpdateRequest(@NotBlank @Size(max = 150) String name, @Size(max = 200) String contact, @Size(max = 100) String paymentTerms, @NotNull Long version) { }

record SupplierResponse(UUID id, String code, String name, String contact, String paymentTerms, boolean active, long version) {
    static SupplierResponse of(Supplier s) {
        return new SupplierResponse(s.getId(), s.getCode(), s.getName(), s.getContact(), s.getPaymentTerms(), s.isActive(), s.getVersion());
    }
}
