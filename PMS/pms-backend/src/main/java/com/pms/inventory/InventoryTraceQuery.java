package com.pms.inventory;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Read-only trace lookups over inv.* (lots, serials, pallets, balances) without crossing schema ownership. */
public interface InventoryTraceQuery {

    record LotRef(UUID id, UUID itemId, String lotNo, Instant expiresAt, String origin, String status) { }

    record SerialRef(UUID id, UUID itemId, String itemCode, String serialNo, UUID lotId, String lotNo,
                     String status, UUID factoryId, UUID warehouseId, UUID binId) { }

    record PalletSummary(UUID palletId, String code, UUID factoryId, UUID warehouseId, UUID binId, String status) { }

    record PalletLine(UUID itemId, UUID lotId, String lotNo, String inventoryClass, BigDecimal qty, List<String> serials) { }

    record PalletDetail(PalletSummary summary, List<PalletLine> contents) { }

    record LotStockLocation(UUID factoryId, UUID warehouseId, UUID binId, UUID itemId, UUID lotId, String lotNo,
                            String inventoryClass, BigDecimal qtyOnHand) { }

    List<LotRef> findLotsByNo(String lotNo);

    Optional<LotRef> findLotById(UUID lotId);

    List<SerialRef> findSerialsByNo(String serialNo);

    Optional<SerialRef> findSerialById(UUID serialId);

    Optional<PalletDetail> findPalletByCode(String code, Set<UUID> visibleFactories);

    Optional<PalletDetail> findPalletById(UUID palletId, Set<UUID> visibleFactories);

    Map<UUID, List<PalletSummary>> palletsForLots(Collection<UUID> lotIds, Set<UUID> visibleFactories);

    List<PalletSummary> palletsForSerial(String serialNo, Set<UUID> visibleFactories);

    List<LotStockLocation> findLotStockLocations(Collection<UUID> lotIds, Set<UUID> visibleFactories);
}
