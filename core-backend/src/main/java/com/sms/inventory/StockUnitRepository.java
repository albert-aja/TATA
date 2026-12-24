package com.sms.inventory;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StockUnitRepository extends JpaRepository<StockUnit, UUID> {

    @Query("""
            select su from StockUnit su
            where (:storeId is null or su.currentStore.id = :storeId)
              and (:variantId is null or su.productVariant.id = :variantId)
              and (:availability is null or su.availabilityStatus = :availability)
            order by su.createdAt desc
            """)
    List<StockUnit> search(@Param("storeId") UUID storeId, @Param("variantId") UUID variantId,
                            @Param("availability") StockAvailability availability);

    List<StockUnit> findByReservedForSoItemIdIn(List<UUID> soItemIds);

    long countByCurrentStoreIdAndProductVariantIdAndAvailabilityStatus(
            UUID storeId, UUID variantId, StockAvailability availability);

    long countByProductVariantIdAndAvailabilityStatus(
            UUID variantId, StockAvailability availability);

    List<StockUnit> findByCurrentStoreIdAndProductVariantIdAndAvailabilityStatus(
            UUID storeId, UUID variantId, StockAvailability availability);

    /**
     * Locks up to {@code limit} free units until the caller's transaction ends. Units another transaction is
     * claiming are skipped, so two buyers never get the same one.
     */
    @Query(value = """
            select * from stock_unit
            where current_store_id = :storeId and product_variant_id = :variantId
              and availability_status = 'AVAILABLE'
              -- allocating a unit leaves it AVAILABLE, but it already belongs to an order
              and not exists (select 1 from sales_order_item_stock_unit a
                              where a.stock_unit_id = stock_unit.id and a.released_at is null)
            order by created_at
            limit :limit
            for update skip locked
            """, nativeQuery = true)
    List<StockUnit> claimAvailable(@Param("storeId") UUID storeId, @Param("variantId") UUID variantId,
                                   @Param("limit") int limit);

    boolean existsByManufacturerSerial(String manufacturerSerial);
}
