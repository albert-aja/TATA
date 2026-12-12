package com.pms.org;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

record ShiftCreateRequest(@NotNull UUID factoryId, @NotBlank @Size(max = 30) String code, @NotBlank @Size(max = 120) String name,
                         @NotNull LocalTime startTime, @NotNull LocalTime endTime,
                         @Min(0) @Max(1439) Integer breakMinutes, Boolean crossesMidnight) { }

record ShiftUpdateRequest(@NotBlank @Size(max = 120) String name, @NotNull LocalTime startTime, @NotNull LocalTime endTime,
                         @Min(0) @Max(1439) Integer breakMinutes, Boolean crossesMidnight, Boolean active, Long version) { }

record ShiftResponse(UUID id, UUID factoryId, String code, String name, LocalTime startTime, LocalTime endTime,
                     int breakMinutes, boolean crossesMidnight, boolean active, long version) { }

record ShiftCalendarRequest(@NotNull UUID factoryId, @NotNull LocalDate shiftDate, @NotNull UUID shiftId,
                            Boolean isWorking, @Size(max = 300) String note) { }

record ShiftCalendarResponse(UUID id, UUID factoryId, LocalDate shiftDate, UUID shiftId, String shiftCode,
                             String shiftName, boolean working, String note) { }

record WorkstationShiftRequest(@NotNull UUID workstationId, @NotNull UUID shiftId,
                               @NotNull LocalDate effectiveFrom, LocalDate effectiveTo) { }

record WorkstationShiftResponse(UUID id, UUID factoryId, UUID workstationId, String workstationCode, String workstationName,
                                UUID shiftId, String shiftCode, String shiftName,
                                LocalDate effectiveFrom, LocalDate effectiveTo, boolean active) { }

record WorkstationSummary(UUID id, UUID factoryId, String code, String name, String type, boolean active) { }

record PagedItems<T>(java.util.List<T> items, long totalCount) { }
