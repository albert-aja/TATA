package com.pms.platform.trace;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Platform seam letting quality trace downstream work orders and output lots produced from affected component lots. */
public interface ProductionGenealogyPort {

    record DownstreamWoLot(UUID factoryId, UUID woId, String woNo, UUID outputItemId,
                           UUID outputLotId, String outputLotNo, BigDecimal outputQty) { }

    List<DownstreamWoLot> traceDownstreamFromLots(Collection<UUID> componentLotIds, Set<UUID> visibleFactories);
}
