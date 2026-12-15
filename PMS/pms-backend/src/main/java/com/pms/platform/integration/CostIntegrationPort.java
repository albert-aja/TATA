package com.pms.platform.integration;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Cost snapshot sync port implemented by com.pms.cost for digest and version reconciliation. */
public interface CostIntegrationPort {

    record CostDigestEntry(
            UUID costRef,
            int costVersion,
            String costType,
            String factoryRef,
            String itemCode,
            String contentHash,
            Instant publishedAt) { }

    record CostSnapshotView(
            UUID costRef,
            int costVersion,
            String costType,
            String factoryRef,
            String itemCode,
            String baseUom,
            String currency,
            BigDecimal costPerBaseUom,
            String contentHash,
            Instant publishedAt,
            Map<String, BigDecimal> elements) { }

    List<CostDigestEntry> digest(String factoryRef, Instant from);

    Optional<CostSnapshotView> findVersion(UUID costRef, Integer version);
}
