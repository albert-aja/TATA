package com.pms.platform.events;

import java.util.UUID;

/** Emitted when a document is submitted for approval (factory-scoped when factoryId != null, else org-wide). */
public record ApprovalRequestedEvent(String docType, UUID entityId, String docRef, UUID factoryId,
                                     String requiredPermission, UUID submittedBy) { }
