package com.pms.procurement;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface GoodsReceiptRepository extends JpaRepository<GoodsReceipt, UUID>, JpaSpecificationExecutor<GoodsReceipt> {

    Optional<GoodsReceipt> findByCommandId(UUID commandId);

    boolean existsByPostCommandIdAndIdNot(UUID postCommandId, UUID id);

    /** Row lock on the header: two concurrent posts or a post racing an edit/cancel serialize here. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from GoodsReceipt g where g.id = :id")
    Optional<GoodsReceipt> lockById(UUID id);
}
