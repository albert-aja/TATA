package com.pms.platform.scope;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Read-only view of org shifts and workstation shift schedules exposed to production modules. */
public interface ShiftDirectory {

    record ShiftRef(UUID id, UUID factoryId, String code, String name, LocalTime startTime, LocalTime endTime,
                    int breakMinutes, boolean crossesMidnight, boolean active) { }

    Optional<ShiftRef> findShift(UUID shiftId);

    Optional<ShiftRef> currentShiftForWorkstation(UUID workstationId, Instant at);

    Map<UUID, Integer> plannedMinutesByWorkstation(UUID factoryId, LocalDate from, LocalDate to);
}
