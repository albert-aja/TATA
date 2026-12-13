package com.pms.cost;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface CostLifecycleHistoryRepository extends JpaRepository<CostLifecycleHistory, UUID> {
    List<CostLifecycleHistory> findByEntityTypeAndEntityIdOrderByAtAsc(
            CostLifecycleEntityType entityType, UUID entityId);
}

interface CostRateRepository extends JpaRepository<CostRate, UUID> {
    List<CostRate> findByFactoryIdInOrderByEffectiveFromDescCreatedAtDesc(Collection<UUID> factoryIds);

    List<CostRate> findByFactoryIdAndRateTypeAndWorkstationIdAndStatusOrderByEffectiveFromDesc(
            UUID factoryId, CostRateType rateType, UUID workstationId, CostLifecycleStatus status);

    @Query("""
            select r from CostRate r
             where r.factoryId = :factoryId
               and r.rateType = :rateType
               and (:workstationId is null and r.workstationId is null or r.workstationId = :workstationId)
               and r.effectiveFrom <= :asOf
               and r.status in ('APPROVED', 'EFFECTIVE', 'SUPERSEDED')
             order by r.effectiveFrom desc""")
    List<CostRate> findEffectiveCandidates(
            @Param("factoryId") UUID factoryId,
            @Param("rateType") CostRateType rateType,
            @Param("workstationId") UUID workstationId,
            @Param("asOf") LocalDate asOf);

    @Query("""
            select r from CostRate r
             where r.factoryId = :factoryId
               and r.effectiveFrom <= :asOf
               and r.status in ('APPROVED', 'EFFECTIVE', 'SUPERSEDED')
             order by r.rateType asc, r.workstationId nulls last, r.effectiveFrom desc""")
    List<CostRate> findAllEffectiveCandidatesForFactory(
            @Param("factoryId") UUID factoryId,
            @Param("asOf") LocalDate asOf);

    @Query("select r from CostRate r where r.status = 'APPROVED' and r.effectiveFrom <= :today")
    List<CostRate> findDueForActivation(@Param("today") LocalDate today);
}

interface OverheadPoolRepository extends JpaRepository<OverheadPool, UUID> {
    List<OverheadPool> findByFactoryIdInOrderByCodeAsc(Collection<UUID> factoryIds);

    List<OverheadPool> findByFactoryIdAndActiveTrueOrderByCodeAsc(UUID factoryId);

    boolean existsByFactoryIdAndCodeIgnoreCase(UUID factoryId, String code);
}

interface OverheadAllocationRuleRepository extends JpaRepository<OverheadAllocationRule, UUID> {
    List<OverheadAllocationRule> findByPoolIdInOrderByRuleNoDesc(Collection<UUID> poolIds);

    List<OverheadAllocationRule> findByPoolIdAndStatusOrderByEffectiveFromDesc(UUID poolId, CostLifecycleStatus status);

    @Query("select coalesce(max(r.ruleNo), 0) from OverheadAllocationRule r where r.poolId = :poolId")
    int maxRuleNo(@Param("poolId") UUID poolId);

    @Query("""
            select r from OverheadAllocationRule r
             where r.poolId = :poolId
               and r.effectiveFrom <= :asOf
               and r.status in ('APPROVED', 'EFFECTIVE', 'SUPERSEDED')
             order by r.effectiveFrom desc, r.ruleNo desc""")
    List<OverheadAllocationRule> findEffectiveCandidates(
            @Param("poolId") UUID poolId,
            @Param("asOf") LocalDate asOf);

    @Query("select r from OverheadAllocationRule r where r.status = 'APPROVED' and r.effectiveFrom <= :today")
    List<OverheadAllocationRule> findDueForActivation(@Param("today") LocalDate today);
}

interface StandardCostSeriesRepository extends JpaRepository<StandardCostSeries, UUID> {
    Optional<StandardCostSeries> findByItemIdAndFactoryId(UUID itemId, UUID factoryId);

    List<StandardCostSeries> findByFactoryIdIn(Collection<UUID> factoryIds);
}

interface StandardCostRevisionRepository extends JpaRepository<StandardCostRevision, UUID> {
    List<StandardCostRevision> findBySeriesIdInOrderByEffectiveFromDescRevisionNoDesc(Collection<UUID> seriesIds);

    List<StandardCostRevision> findBySeriesIdAndStatusOrderByEffectiveFromDescRevisionNoDesc(
            UUID seriesId, CostLifecycleStatus status);

    @Query("select coalesce(max(r.revisionNo), 0) from StandardCostRevision r where r.seriesId = :seriesId")
    int maxRevisionNo(@Param("seriesId") UUID seriesId);

    @Query("""
            select r from StandardCostRevision r
             where r.seriesId = :seriesId
               and r.effectiveFrom <= :asOf
               and r.status in ('APPROVED', 'EFFECTIVE', 'SUPERSEDED')
             order by r.effectiveFrom desc, r.revisionNo desc""")
    List<StandardCostRevision> findEffectiveCandidates(
            @Param("seriesId") UUID seriesId,
            @Param("asOf") LocalDate asOf);

    @Query("select r from StandardCostRevision r where r.status = 'APPROVED' and r.effectiveFrom <= :today")
    List<StandardCostRevision> findDueForActivation(@Param("today") LocalDate today);
}

interface StandardCostElementRepository extends JpaRepository<StandardCostElement, UUID> {
    List<StandardCostElement> findByRevisionIdOrderByLineNoAsc(UUID revisionId);

    void deleteByRevisionId(UUID revisionId);
}

interface CostLedgerRepository extends JpaRepository<CostLedgerEntry, UUID> {
    List<CostLedgerEntry> findByFactoryIdInOrderByOccurredAtDesc(Collection<UUID> factoryIds);

    List<CostLedgerEntry> findByWoIdOrderByOccurredAtAsc(UUID woId);

    boolean existsByWoIdAndSourceRef(UUID woId, String sourceRef);
}

interface ProductionCostRepository extends JpaRepository<ProductionCost, UUID> {
    List<ProductionCost> findByFactoryIdInOrderByUpdatedAtDesc(Collection<UUID> factoryIds);

    List<ProductionCost> findByWoIdOrderByCostVersionDesc(UUID woId);

    Optional<ProductionCost> findFirstByWoIdAndStatusOrderByCostVersionDesc(UUID woId, ProductionCostStatus status);

    @Query("select coalesce(max(p.costVersion), 0) from ProductionCost p where p.woId = :woId")
    int maxVersionForWo(@Param("woId") UUID woId);
}

interface ProductionCostElementRepository extends JpaRepository<ProductionCostElement, UUID> {
    List<ProductionCostElement> findByProductionCostIdOrderByCostElementAsc(UUID productionCostId);

    void deleteByProductionCostId(UUID productionCostId);
}

interface ProductionCostUnitRepository extends JpaRepository<ProductionCostUnit, UUID> {
    List<ProductionCostUnit> findByProductionCostIdOrderBySerialNoAsc(UUID productionCostId);

    void deleteByProductionCostId(UUID productionCostId);
}

interface ProductionCostCompletenessRepository extends JpaRepository<ProductionCostCompleteness, UUID> {
    List<ProductionCostCompleteness> findByProductionCostIdOrderByComponentAsc(UUID productionCostId);

    Optional<ProductionCostCompleteness> findByProductionCostIdAndComponent(
            UUID productionCostId, CompletenessComponent component);
}

interface CostAdjustmentRepository extends JpaRepository<CostAdjustment, UUID> {
    List<CostAdjustment> findByFactoryIdInOrderByCreatedAtDesc(Collection<UUID> factoryIds);

    List<CostAdjustment> findByProductionCostIdOrderByCreatedAtDesc(UUID productionCostId);
}

interface ProductionVarianceRepository extends JpaRepository<ProductionVariance, UUID> {
    List<ProductionVariance> findByProductionCostIdOrderByCostElementAscVarianceTypeAsc(UUID productionCostId);

    List<ProductionVariance> findByProductionCostIdInOrderByCostElementAsc(Collection<UUID> productionCostIds);

    void deleteByProductionCostId(UUID productionCostId);
}
