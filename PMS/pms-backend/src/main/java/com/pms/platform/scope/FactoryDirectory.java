package com.pms.platform.scope;

import java.util.Optional;
import java.util.UUID;

/** Factory facts other modules need (document numbering code and time zone) without touching org tables. */
public interface FactoryDirectory {

    record FactoryRef(UUID id, String code, String timezone) { }

    Optional<FactoryRef> find(UUID factoryId);
}
