package com.pms.platform.events;

import java.util.UUID;

/** Emitted when a QC inspection completes (PASSED, FAILED, or CONDITIONAL). */
public record QcInspectionCompletedEvent(
        UUID inspectionId,
        String inspectionNo,
        UUID factoryId,
        String inspectionType,
        String subjectType,
        UUID subjectId,
        UUID itemId,
        String itemCode,
        UUID lotId,
        String lotNo,
        String status,
        String decisionNote,
        UUID actorId) {
}
