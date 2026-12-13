package com.pms.item;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.Map;
import java.util.UUID;

record ItemRequest(@NotBlank @Size(max = 40) @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._-]*", message = "letters, digits, . _ - only; must start with a letter or digit") String code,
                   @NotBlank @Size(max = 200) String name, @NotBlank String kind, UUID categoryId, @NotBlank String baseUom,
                   boolean isLotTracked, boolean isSerialTracked, Map<String, Object> lotPolicy, Map<String, Object> serialPolicy,
                   @Positive Integer shelfLifeDays, @Size(max = 14) String gtin, boolean isPurchased, boolean isManufactured,
                   boolean isSoldExternally, String costGranularity, Map<String, Object> attributes) { }

record ItemUpdateRequest(@NotBlank @Size(max = 200) String name, UUID categoryId, boolean isLotTracked, boolean isSerialTracked,
                         Map<String, Object> lotPolicy, Map<String, Object> serialPolicy, @Positive Integer shelfLifeDays,
                         @Size(max = 14) String gtin, boolean isPurchased, boolean isManufactured, boolean isSoldExternally,
                         String costGranularity, Map<String, Object> attributes, @NotNull Long version) { }

record ItemResponse(UUID id, String code, String name, ItemKind kind, UUID categoryId, String baseUom, boolean isLotTracked,
                    boolean isSerialTracked, Map<String, Object> lotPolicy, Map<String, Object> serialPolicy, Integer shelfLifeDays,
                    String gtin, boolean isPurchased, boolean isManufactured, boolean isSoldExternally, CostGranularity costGranularity,
                    ItemStatus status, Map<String, Object> attributes, long version) { }
