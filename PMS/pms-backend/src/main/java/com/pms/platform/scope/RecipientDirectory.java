package com.pms.platform.scope;

import java.util.Set;
import java.util.UUID;

/** Read-only recipient lookup for notifications, respecting effective IAM grants and org/factory hierarchy. */
public interface RecipientDirectory {

    /** Active staff profile ids holding {@code permission} at {@code factoryId} (including ORG and parent LEGAL_ENTITY grants). */
    Set<UUID> recipientsForFactoryPermission(String permission, UUID factoryId, UUID excludeUserId);

    /** Active staff profile ids holding an organization-wide {@code permission}. */
    Set<UUID> recipientsForOrgWidePermission(String permission, UUID excludeUserId);
}
