package com.pms.platform.scope;

/** Resolved access scope of the current user. Skeleton in Task 4; completed in Task 5. */
public final class ScopeContext {

    private static final ScopeContext EMPTY = new ScopeContext();

    private ScopeContext() { }

    public static ScopeContext empty() {
        return EMPTY;
    }
}
