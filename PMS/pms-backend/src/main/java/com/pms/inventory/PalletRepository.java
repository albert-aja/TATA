package com.pms.inventory;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface PalletRepository extends JpaRepository<Pallet, UUID>, JpaSpecificationExecutor<Pallet> {
    Optional<Pallet> findByCommandId(UUID commandId);

    /** Row lock: serializes content edits, close/reopen and putaway completion for one pallet. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Pallet p where p.id = :id")
    Optional<Pallet> lockById(UUID id);
}
