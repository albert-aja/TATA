package com.pms.routing;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

record OperationRequest(@NotNull @Positive Integer seq, @NotBlank @Size(max = 150) String name, @NotBlank @Size(max = 40) String workstationType,
                        BigDecimal setupMin, BigDecimal runMinPerUnit, Boolean qcRequired, @Size(max = 300) String description,
                        BigDecimal idealCycleSeconds) { }

/** Content of one version. {@code version} is the optimistic-lock token and is required when editing a draft. */
record RoutingVersionRequest(@Size(max = 500) String changeNote, @NotEmpty @Valid List<OperationRequest> operations, Long version) { }

record CreateRoutingRequest(@NotNull UUID itemId, @NotNull @Valid RoutingVersionRequest content) { }

record NoteRequest(@Size(max = 500) String note) { }

record RejectNoteRequest(@NotBlank @Size(max = 500) String note) { }

record AssignmentRequest(@NotNull UUID workstationId) { }

record AssignmentResponse(UUID factoryId, UUID workstationId, String workstationCode) { }

record OperationResponse(int seq, String name, String workstationType, BigDecimal setupMin, BigDecimal runMinPerUnit, boolean qcRequired,
                         String description, BigDecimal idealCycleSeconds, List<AssignmentResponse> assignments) { }

record RoutingVersionResponse(UUID id, UUID routingId, int versionNo, String status, String changeNote, UUID createdBy, UUID submittedBy,
                              UUID approvedBy, Instant decidedAt, String decisionNote, long version, List<OperationResponse> operations) { }

record RoutingVersionSummary(UUID id, int versionNo, String status, UUID createdBy, Instant createdAt, Instant decidedAt, String changeNote) { }

record RoutingResponse(UUID id, UUID itemId, String itemCode, String itemName, String status, UUID currentVersionId, Integer currentVersionNo,
                       List<RoutingVersionSummary> versions) { }

record RoutingSummary(UUID id, UUID itemId, String itemCode, String itemName, String status, Integer currentVersionNo, Integer openVersionNo,
                      String openVersionStatus) { }

record WorkstationResponse(UUID id, UUID factoryId, String code, String name, String type, boolean active) { }
