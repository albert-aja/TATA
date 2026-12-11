package com.pms.platform.scope;

import java.util.UUID;

/** Lets other modules verify that a scope target exists without touching org tables. */
public interface LocationDirectory {
    boolean exists(String scopeType, UUID scopeId);
}
