package com.pms.notification;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

record NotificationResponse(UUID id, UUID factoryId, String type, String title, String body,
                            String entityType, UUID entityId, Instant readAt, Instant createdAt) { }

record NotificationPage(List<NotificationResponse> items, long totalCount) { }

record UnreadCountResponse(long count) { }

record ReadAllResponse(int markedRead) { }
