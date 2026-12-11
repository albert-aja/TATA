package com.pms.item;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

record CategoryRequest(@NotBlank @Size(max = 40) @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._-]*", message = "letters, digits, . _ - only") String code,
                       @NotBlank @Size(max = 150) String name, UUID parentId) { }

record CategoryUpdateRequest(@NotBlank @Size(max = 150) String name, UUID parentId, @NotNull Boolean active, @NotNull Long version) { }

record CategoryResponse(UUID id, String code, String name, UUID parentId, boolean active, long version) {
    static CategoryResponse of(Category c) { return new CategoryResponse(c.getId(), c.getCode(), c.getName(), c.getParentId(), c.isActive(), c.getVersion()); }
}
