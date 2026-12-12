package com.pms.inventory;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface PutawayTaskRepository extends JpaRepository<PutawayTask, UUID>, JpaSpecificationExecutor<PutawayTask> {
    Optional<PutawayTask> findByCommandId(UUID commandId);

    boolean existsByDoneCommandIdAndIdNot(UUID doneCommandId, UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from PutawayTask t where t.id = :id")
    Optional<PutawayTask> lockById(UUID id);
}
