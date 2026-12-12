package com.pms.wo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

record DowntimeCategoryCreateRequest(@NotBlank @Size(max = 30) String code, @NotBlank @Size(max = 120) String name, Boolean planned) { }

record DowntimeCategoryUpdateRequest(@NotBlank @Size(max = 120) String name, Boolean planned, Boolean active) { }

record DowntimeCategoryResponse(UUID id, String code, String name, boolean planned, boolean active) { }

record StartDowntimeRequest(@NotNull UUID workstationId, @NotBlank @Size(max = 30) String categoryCode,
                           UUID woId, UUID shiftId, @Size(max = 300) String reason, Instant startedAt) { }

record StopDowntimeRequest(Instant endedAt, @Size(max = 300) String reason) { }

record DowntimeEventResponse(UUID id, UUID factoryId, UUID workstationId, String workstationCode,
                             UUID woId, String woNo, UUID shiftId, UUID categoryId, String categoryCode,
                             boolean planned, String reason, Instant startedAt, Instant endedAt,
                             Long durationSeconds, UUID recordedBy, UUID stoppedBy, boolean duplicate) { }

record DowntimePage(List<DowntimeEventResponse> items, long totalCount) { }
