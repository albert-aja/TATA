package com.sms.sales;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SalesOrderRepository extends JpaRepository<SalesOrder, UUID> {

    Optional<SalesOrder> findByNumber(String number);

    /** Unpaid orders of a customer that are still inside their payment window. */
    @Query("""
            select count(so) from SalesOrder so
            where so.customer.id = :customerId and so.status = com.sms.sales.SalesOrderStatus.CONFIRMED
              and so.depositPaid = false and so.paymentExpiresAt > :now
            """)
    long countOpenHolds(@Param("customerId") UUID customerId, @Param("now") java.time.Instant now);

    List<SalesOrder> findByCustomer_IdOrCustomer_PrimaryEmailIgnoreCaseOrderByCreatedAtDesc(UUID customerId, String email);

    @Query("""
            select so from SalesOrder so
            where (:storeId is null or so.store.id = :storeId)
              and (:customerId is null or so.customer.id = :customerId)
              and (:status is null or so.status = :status)
            order by so.createdAt desc
            """)
    List<SalesOrder> search(@Param("storeId") UUID storeId, @Param("customerId") UUID customerId,
                             @Param("status") SalesOrderStatus status);
}
