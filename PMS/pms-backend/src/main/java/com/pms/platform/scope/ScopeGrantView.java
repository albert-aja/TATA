package com.pms.platform.scope;

import java.util.UUID;

/** One effective (permission, scope) pair of a staff member. scopeId is null for ORG. */
public record ScopeGrantView(String permissionCode, String scopeType, UUID scopeId) {
}
