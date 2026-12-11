package com.pms.item;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.UUID;

record UomRequest(@NotBlank @Size(max = 10) @Pattern(regexp = "[A-Za-z0-9]+", message = "letters and digits only") String code,
                  @NotBlank @Size(max = 60) String name, @NotBlank String dimension) { }

record UomResponse(String code, String name, String dimension) {
    static UomResponse of(Uom u) { return new UomResponse(u.getCode(), u.getName(), u.getDimension()); }
}

record ConversionRequest(UUID itemId, @NotBlank String fromUom, @NotBlank String toUom, @NotNull @Positive @Digits(integer = 12, fraction = 6) BigDecimal factor) { }

record ConversionResponse(UUID id, UUID itemId, String fromUom, String toUom, BigDecimal factor) {
    static ConversionResponse of(UomConversion c) { return new ConversionResponse(c.getId(), c.getItemId(), c.getFromUom(), c.getToUom(), c.getFactor()); }
}
