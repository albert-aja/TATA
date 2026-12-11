package com.pms.org;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

record LegalEntityRequest(@NotBlank @Size(max = 30) String code, @NotBlank @Size(max = 150) String name,
                          @Size(max = 60) String registrationNo) { }

record LegalEntityResponse(UUID id, String code, String name, String registrationNo, boolean active) {
    static LegalEntityResponse of(LegalEntity e) {
        return new LegalEntityResponse(e.getId(), e.getCode(), e.getName(), e.getRegistrationNo(), e.isActive());
    }
}

record FactoryRequest(@NotNull UUID legalEntityId, @NotBlank @Size(max = 30) String code,
                      @NotBlank @Size(max = 150) String name, @Size(max = 300) String address,
                      @Size(max = 60) String timezone) { }

record FactoryResponse(UUID id, String code, String name, UUID legalEntityId, String address, String timezone, boolean active) {
    static FactoryResponse of(Factory f) {
        return new FactoryResponse(f.getId(), f.getCode(), f.getName(), f.getLegalEntityId(), f.getAddress(), f.getTimezone(), f.isActive());
    }
}

record WarehouseRequest(@NotBlank @Size(max = 30) String code, @NotBlank @Size(max = 150) String name, String type) { }

record WarehouseResponse(UUID id, UUID factoryId, String code, String name, String type, boolean active) {
    static WarehouseResponse of(Warehouse w) {
        return new WarehouseResponse(w.getId(), w.getFactoryId(), w.getCode(), w.getName(), w.getType(), w.isActive());
    }
}
