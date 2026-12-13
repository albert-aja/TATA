package com.pms.platform.scope;

import java.util.Optional;
import java.util.UUID;

/** Factory facts other modules need (document numbering code, time zone, legal entity) without touching org tables. */
public interface FactoryDirectory {

    record FactoryRef(UUID id, String code, String timezone, UUID legalEntityId, String legalEntityCode) {
        public FactoryRef(UUID id, String code, String timezone) {
            this(id, code, timezone, null, null);
        }
    }

    Optional<FactoryRef> find(UUID factoryId);
}
