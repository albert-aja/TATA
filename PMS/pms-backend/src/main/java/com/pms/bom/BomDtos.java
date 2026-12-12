package com.pms.bom;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

record BomLineRequest(@NotNull UUID componentItemId, @NotNull BigDecimal qtyPerBase, @NotBlank @Size(max = 10) String uom, BigDecimal scrapPct,
                      @Size(max = 10) String issueMethod, Boolean optional, @Size(max = 300) String note) { }

/** Content of one version. {@code version} is the optimistic-lock token and is required when editing a draft. */
record BomVersionRequest(@NotNull BigDecimal baseQty, @NotBlank @Size(max = 10) String baseUom, BigDecimal yieldPct,
                         @Size(max = 500) String changeNote, @NotEmpty @Valid List<BomLineRequest> lines, Long version) { }

record CreateBomRequest(@NotNull UUID itemId, @NotNull @Valid BomVersionRequest content) { }

record NoteRequest(@Size(max = 500) String note) { }

record RejectNoteRequest(@NotBlank @Size(max = 500) String note) { }

record BomLineResponse(int lineNo, UUID componentItemId, String componentCode, String componentName, BigDecimal qtyPerBase, String uom,
                       BigDecimal scrapPct, String issueMethod, boolean optional, String note) { }

record BomVersionResponse(UUID id, UUID bomId, int versionNo, String status, BigDecimal baseQty, String baseUom, BigDecimal yieldPct,
                          String changeNote, UUID createdBy, UUID submittedBy, UUID approvedBy, Instant decidedAt, String decisionNote,
                          long version, List<BomLineResponse> lines) { }

record BomVersionSummary(UUID id, int versionNo, String status, UUID createdBy, Instant createdAt, Instant decidedAt, String changeNote) { }

record BomResponse(UUID id, UUID itemId, String itemCode, String itemName, String status, UUID currentVersionId, Integer currentVersionNo,
                   List<BomVersionSummary> versions) { }

record BomSummary(UUID id, UUID itemId, String itemCode, String itemName, String status, Integer currentVersionNo, Integer openVersionNo,
                  String openVersionStatus) { }

record ChangedLine(UUID componentItemId, String componentCode, BomLineResponse before, BomLineResponse after) { }

record BomDiffResponse(int fromVersionNo, int toVersionNo, boolean headerChanged, List<BomLineResponse> added, List<BomLineResponse> removed,
                       List<ChangedLine> changed) { }
