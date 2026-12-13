package com.pms.cost;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Public API exposed by {@code com.pms.cost} for downstream production costing (Phase 4e). */
public interface StandardCostQuery {

    record ElementView(int lineNo, String costElement, UUID componentItemId, String rtgOperationRef,
                       UUID costRateId, UUID overheadAllocationRuleId, BigDecimal qtyPerBase,
                       BigDecimal unitPriceOrRate, String priceSource, BigDecimal amountPerBaseUom) { }

    record EffectiveStandard(UUID revisionId, UUID seriesId, UUID itemId, UUID factoryId, UUID legalEntityId,
                             int revisionNo, String kind, String costingBasis, LocalDate effectiveFrom,
                             String baseUom, String currency, BigDecimal totalPerBaseUom, String contentHash,
                             List<ElementView> elements) { }

    Optional<EffectiveStandard> effectiveStandard(UUID itemId, UUID factoryId, LocalDate asOf);
}
