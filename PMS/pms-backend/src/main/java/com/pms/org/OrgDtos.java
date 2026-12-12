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

record BinRequest(@NotBlank @Size(max = 40) String code, @Size(max = 20) String zone, @Size(max = 20) String aisle, @Size(max = 20) String rack,
                  @Size(max = 20) String level, @Size(max = 20) String position, @Size(max = 30) String binType, @Size(max = 200) String capacityNote) { }

record BinResponse(UUID id, UUID warehouseId, String code, String zone, String aisle, String rack, String level, String position,
                   String binType, String capacityNote, boolean active) {
    static BinResponse of(Bin b) {
        return new BinResponse(b.getId(), b.getWarehouseId(), b.getCode(), b.getZone(), b.getAisle(), b.getRack(), b.getLevel(), b.getPosition(),
                b.getBinType(), b.getCapacityNote(), b.isActive());
    }
}
