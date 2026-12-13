package com.pms.cost;

import com.pms.item.ItemInfo;
import com.pms.item.ItemQuery;
import com.pms.platform.audit.AuditService;
import com.pms.platform.cost.WorkOrderCostPort;
import com.pms.platform.events.ApprovalRequestedEvent;
import com.pms.platform.integration.OutboxMessage;
import com.pms.platform.integration.OutboxService;
import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@Transactional
class ProductionCostService {

    private static final BigDecimal SIXTY = new BigDecimal("60");
    private static final Set<String> CLOSED_WO_STATUSES = Set.of("COMPLETED", "CLOSED");

    private final CostLedgerRepository ledgerRepo;
    private final ProductionCostRepository prodRepo;
    private final ProductionCostElementRepository elRepo;
    private final ProductionCostUnitRepository unitRepo;
    private final ProductionCostCompletenessRepository compRepo;
    private final CostAdjustmentRepository adjRepo;
    private final ProductionVarianceRepository varRepo;
    private final CostRateRepository rateRepo;
    private final OverheadPoolRepository poolRepo;
    private final OverheadAllocationRuleRepository ohRuleRepo;
    private final StandardCostQuery standardQuery;
    private final WorkOrderCostPort woPort;
    private final ItemQuery items;
    private final FactoryDirectory factories;
    private final CostSupportService support;
    private final ScopeGuard scope;
    private final OutboxService outbox;
    private final AuditService audit;
    private final ApplicationEventPublisher events;
    private final JsonMapper json;
    private final Clock clock;

    ProductionCostService(
            CostLedgerRepository ledgerRepo, ProductionCostRepository prodRepo,
            ProductionCostElementRepository elRepo, ProductionCostUnitRepository unitRepo,
            ProductionCostCompletenessRepository compRepo, CostAdjustmentRepository adjRepo,
            ProductionVarianceRepository varRepo, CostRateRepository rateRepo,
            OverheadPoolRepository poolRepo, OverheadAllocationRuleRepository ohRuleRepo,
            StandardCostQuery standardQuery, WorkOrderCostPort woPort, ItemQuery items,
            FactoryDirectory factories, CostSupportService support, ScopeGuard scope,
            OutboxService outbox, AuditService audit, ApplicationEventPublisher events,
            JsonMapper json, Clock clock) {
        this.ledgerRepo = ledgerRepo;
        this.prodRepo = prodRepo;
        this.elRepo = elRepo;
        this.unitRepo = unitRepo;
        this.compRepo = compRepo;
        this.adjRepo = adjRepo;
        this.varRepo = varRepo;
        this.rateRepo = rateRepo;
        this.poolRepo = poolRepo;
        this.ohRuleRepo = ohRuleRepo;
        this.standardQuery = standardQuery;
        this.woPort = woPort;
        this.items = items;
        this.factories = factories;
        this.support = support;
        this.scope = scope;
        this.outbox = outbox;
        this.audit = audit;
        this.events = events;
        this.json = json;
        this.clock = clock;
    }

    // ------------------------------------------------------------ Ledger
    @Transactional(readOnly = true)
    List<CostLedgerResponse> listLedger(UUID factoryId, UUID woId) {
        if (woId != null) {
            WorkOrderCostPort.WoCostSnapshot wo = requireWo(woId);
            support.requireFactory("COST_VIEW", wo.factoryId());
            return ledgerRepo.findByWoIdOrderByOccurredAtAsc(woId).stream()
                    .map(ProductionCostService::toLedgerDto)
                    .toList();
        }
        Set<UUID> readable = support.readableFactories(factoryId);
        if (readable.isEmpty()) {
            return List.of();
        }
        return ledgerRepo.findByFactoryIdInOrderByOccurredAtDesc(readable).stream()
                .map(ProductionCostService::toLedgerDto)
                .toList();
    }

    CostLedgerResponse postManualLedger(CostLedgerRequest req) {
        requireAnyPrepareOrFinalize(req.factoryId());
        FactoryDirectory.FactoryRef factory = support.requireFactoryRef(req.factoryId());
        if (factory.legalEntityId() == null) {
            throw new BusinessRuleException("Factory missing legal entity");
        }
        items.find(req.itemId()).orElseThrow(() -> new NotFoundException("Item not found: " + req.itemId()));
        if (req.woId() != null) {
            WorkOrderCostPort.WoCostSnapshot wo = requireWo(req.woId());
            if (!wo.factoryId().equals(req.factoryId())) {
                throw new BusinessRuleException("Work order belongs to another factory");
            }
        }
        String currency = CostValidation.requireCurrencyIdr(req.currency());
        ActualCostElement element = parseElement(req.costElement());
        InventoryCostState state = parseState(req.inventoryState());

        CostLedgerEntry entry = new CostLedgerEntry();
        entry.setOccurredAt(clock.instant());
        entry.setFactoryId(req.factoryId());
        entry.setLegalEntityId(factory.legalEntityId());
        entry.setItemId(req.itemId());
        entry.setLotId(req.lotId());
        entry.setWoId(req.woId());
        entry.setQty(CostValidation.scaled(req.qty()));
        entry.setUnitCost(CostValidation.scaled(req.unitCost()));
        entry.setAmount(CostValidation.scaled(req.qty().multiply(req.unitCost())));
        entry.setCurrency(currency);
        entry.setCostElement(element);
        entry.setInventoryState(state);
        entry.setCostRateId(req.costRateId());
        entry.setOverheadAllocationRuleId(req.overheadAllocationRuleId());
        entry.setNote(req.note() == null || req.note().isBlank() ? null : req.note().trim());
        entry.setCreatedBy(support.currentActor());
        entry = ledgerRepo.saveAndFlush(entry);

        CostLedgerResponse res = toLedgerDto(entry);
        audit.record("COST_LEDGER_POSTED", "cost_ledger", entry.getId(), entry.getFactoryId(), null, res);
        return res;
    }

    // ------------------------------------------------------------ Production Costs
    @Transactional(readOnly = true)
    List<ProductionCostSummaryResponse> listProductionCosts(UUID factoryId, UUID woId, String status) {
        if (woId != null) {
            WorkOrderCostPort.WoCostSnapshot wo = requireWo(woId);
            support.requireFactory("COST_VIEW", wo.factoryId());
            ProductionCostStatus st = status == null || status.isBlank() ? null : parseProdStatus(status);
            return prodRepo.findByWoIdOrderByCostVersionDesc(woId).stream()
                    .filter(p -> st == null || p.getStatus() == st)
                    .map(p -> toSummary(p, items.find(p.getItemId()).orElse(null)))
                    .toList();
        }
        Set<UUID> readable = support.readableFactories(factoryId);
        if (readable.isEmpty()) {
            return List.of();
        }
        ProductionCostStatus st = status == null || status.isBlank() ? null : parseProdStatus(status);
        return prodRepo.findByFactoryIdInOrderByUpdatedAtDesc(readable).stream()
                .filter(p -> st == null || p.getStatus() == st)
                .map(p -> toSummary(p, items.find(p.getItemId()).orElse(null)))
                .toList();
    }

    @Transactional(readOnly = true)
    ProductionCostDetailResponse getProductionCost(UUID id) {
        ProductionCost pc = findProd(id);
        support.requireFactory("COST_VIEW", pc.getFactoryId());
        return toDetail(pc);
    }

    ProductionCostDetailResponse computeProvisional(ProductionCostComputeRequest req) {
        WorkOrderCostPort.WoCostSnapshot wo = requireWo(req.woId());
        requireAnyPrepareOrFinalize(wo.factoryId());
        if ("CANCELLED".equals(wo.status())) {
            throw new BusinessRuleException("Cannot compute cost for a cancelled work order");
        }
        if (prodRepo.findFirstByWoIdAndStatusOrderByCostVersionDesc(wo.woId(), ProductionCostStatus.FINAL).isPresent()) {
            throw new ConflictException("Production cost is already FINAL for work order " + wo.woNo() + "; use post-finalization adjustments");
        }

        FactoryDirectory.FactoryRef factory = support.requireFactoryRef(wo.factoryId());
        if (factory.legalEntityId() == null) {
            throw new BusinessRuleException("Factory missing legal entity");
        }
        ItemInfo fgItem = items.find(wo.itemId())
                .orElseThrow(() -> new NotFoundException("Item not found: " + wo.itemId()));
        Instant mfgInstant = wo.actualEnd() != null ? wo.actualEnd()
                : (wo.actualStart() != null ? wo.actualStart() : clock.instant());
        LocalDate costDate = LocalDate.ofInstant(mfgInstant, ZoneOffset.UTC);

        StandardCostQuery.EffectiveStandard std = standardQuery
                .effectiveStandard(fgItem.id(), wo.factoryId(), costDate)
                .orElse(null);

        // 1. Auto-post material consume & scrap movements idempotently
        Map<UUID, BigDecimal> priceCache = req.materialUnitPrices() == null ? Map.of() : req.materialUnitPrices();
        for (WorkOrderCostPort.WoMovementFact mov : wo.movements()) {
            if (!"CONSUME".equals(mov.kind()) && !"SCRAP".equals(mov.kind())) {
                continue;
            }
            String sourceRef = "WO_MOV:" + mov.id();
            if (ledgerRepo.existsByWoIdAndSourceRef(wo.woId(), sourceRef)) {
                continue;
            }
            BigDecimal unitCost = resolveComponentUnitCost(mov.itemId(), mov.itemCode(), wo.factoryId(), costDate, priceCache);
            ActualCostElement element = "SCRAP".equals(mov.kind()) ? ActualCostElement.SCRAP : ActualCostElement.MATERIAL;
            InventoryCostState invState = "SCRAP".equals(mov.kind()) ? InventoryCostState.SCRAP : InventoryCostState.WIP;
            saveAutoLedger(wo.factoryId(), factory.legalEntityId(), mov.itemId(), mov.lotId(), mov.ledgerId(),
                    wo.woId(), sourceRef, mov.qtyBase(), unitCost, element, invState, null, null,
                    mov.kind() + " " + mov.itemCode());
        }

        // 2. Auto-post labor & machine actual minutes per operation idempotently
        List<CostRate> effectiveRates = rateRepo.findAllEffectiveCandidatesForFactory(wo.factoryId(), costDate);
        BigDecimal totalLaborHours = BigDecimal.ZERO;
        BigDecimal totalMachineHours = BigDecimal.ZERO;
        for (WorkOrderCostPort.WoOpFact op : wo.operations()) {
            if (op.actualMinutes() == null || op.actualMinutes().signum() <= 0) {
                continue;
            }
            BigDecimal hours = CostValidation.scaled(op.actualMinutes().divide(SIXTY, 10, RoundingMode.HALF_UP));
            CostRate laborRate = findBestRate(effectiveRates, CostRateType.LABOR, op.workstationId());
            if (laborRate != null) {
                totalLaborHours = totalLaborHours.add(hours);
                String src = "WO_OP_LABOR:" + op.id();
                if (!ledgerRepo.existsByWoIdAndSourceRef(wo.woId(), src)) {
                    saveAutoLedger(wo.factoryId(), factory.legalEntityId(), fgItem.id(), null, null, wo.woId(),
                            src, hours, laborRate.getRatePerHour(), ActualCostElement.LABOR, InventoryCostState.WIP,
                            laborRate.getId(), null, "Labor OP-" + op.seq() + " " + op.name());
                }
            }
            CostRate machineRate = findBestRate(effectiveRates, CostRateType.MACHINE, op.workstationId());
            if (machineRate != null) {
                totalMachineHours = totalMachineHours.add(hours);
                String src = "WO_OP_MACHINE:" + op.id();
                if (!ledgerRepo.existsByWoIdAndSourceRef(wo.woId(), src)) {
                    saveAutoLedger(wo.factoryId(), factory.legalEntityId(), fgItem.id(), null, null, wo.woId(),
                            src, hours, machineRate.getRatePerHour(), ActualCostElement.MACHINE, InventoryCostState.WIP,
                            machineRate.getId(), null, "Machine OP-" + op.seq() + " " + op.name());
                }
            }
        }

        // Gather current ledger rows for WO before overhead allocation
        List<CostLedgerEntry> currentLedger = ledgerRepo.findByWoIdOrderByOccurredAtAsc(wo.woId());
        BigDecimal directMatCost = sumElementAmount(currentLedger, ActualCostElement.MATERIAL);
        BigDecimal directLabCost = sumElementAmount(currentLedger, ActualCostElement.LABOR);
        BigDecimal absorbedLaborHrs = currentLedger.stream()
                .filter(e -> e.getCostElement() == ActualCostElement.LABOR)
                .map(CostLedgerEntry::getQty)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal absorbedMachineHrs = currentLedger.stream()
                .filter(e -> e.getCostElement() == ActualCostElement.MACHINE)
                .map(CostLedgerEntry::getQty)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (absorbedLaborHrs.signum() == 0) absorbedLaborHrs = totalLaborHours;
        if (absorbedMachineHrs.signum() == 0) absorbedMachineHrs = totalMachineHours;

        // 3. Auto-allocate factory overhead pools (delta above already absorbed)
        List<OverheadPool> activePools = poolRepo.findByFactoryIdAndActiveTrueOrderByCodeAsc(wo.factoryId());
        for (OverheadPool pool : activePools) {
            OverheadAllocationRule rule = ohRuleRepo.findEffectiveCandidates(pool.getId(), costDate)
                    .stream().findFirst().orElse(null);
            if (rule == null) {
                continue;
            }
            BigDecimal basisQty = switch (rule.getAllocationBasis()) {
                case LABOR_HOURS -> absorbedLaborHrs;
                case MACHINE_HOURS -> absorbedMachineHrs;
                case PRODUCTION_QTY -> wo.completedBaseQty();
                case DIRECT_LABOR_COST -> directLabCost;
                case DIRECT_MATERIAL_COST -> directMatCost;
            };
            BigDecimal targetOh = CostValidation.scaled(basisQty.multiply(rule.getRatePerBasisUnit()));
            BigDecimal alreadyAbsorbed = currentLedger.stream()
                    .filter(e -> e.getCostElement() == ActualCostElement.OVERHEAD
                            && e.getSourceRef() != null
                            && e.getSourceRef().startsWith("WO_OH:" + pool.getId()))
                    .map(CostLedgerEntry::getAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal delta = CostValidation.scaled(targetOh.subtract(alreadyAbsorbed));
            if (delta.signum() > 0) {
                String src = "WO_OH:" + pool.getId() + ":" + (currentLedger.size() + 1);
                BigDecimal qtyForLedger = basisQty.signum() > 0 ? CostValidation.scaled(basisQty) : BigDecimal.ONE;
                BigDecimal unitForLedger = CostValidation.scaled(delta.divide(qtyForLedger, 10, RoundingMode.HALF_UP));
                CostLedgerEntry ohEntry = saveAutoLedger(wo.factoryId(), factory.legalEntityId(), fgItem.id(),
                        null, null, wo.woId(), src, qtyForLedger, unitForLedger,
                        ActualCostElement.OVERHEAD, InventoryCostState.WIP, null, rule.getId(),
                        "Overhead " + pool.getCode());
                currentLedger = new ArrayList<>(currentLedger);
                currentLedger.add(ohEntry);
            }
        }

        // 4. Upsert PROVISIONAL ProductionCost header
        UUID outLotId = null;
        String outLotNo = null;
        Instant outAt = mfgInstant;
        Set<String> outSerials = new LinkedHashSet<>();
        for (WorkOrderCostPort.WoMovementFact mov : wo.movements()) {
            if ("OUTPUT".equals(mov.kind())) {
                if (mov.lotId() != null) {
                    outLotId = mov.lotId();
                    outLotNo = mov.lotNo();
                }
                outAt = mov.recordedAt();
                if (mov.serials() != null) {
                    outSerials.addAll(mov.serials());
                }
            }
        }

        ProductionCostScope scopeKind = "UNIT".equalsIgnoreCase(fgItem.costGranularity())
                ? ProductionCostScope.UNIT
                : ProductionCostScope.LOT;
        BigDecimal qtyGood = wo.completedBaseQty();

        Map<ActualCostElement, BigDecimal> elementTotals = new EnumMap<>(ActualCostElement.class);
        Map<ActualCostElement, UUID> rateRefByEl = new EnumMap<>(ActualCostElement.class);
        Map<ActualCostElement, UUID> ruleRefByEl = new EnumMap<>(ActualCostElement.class);
        for (CostLedgerEntry e : currentLedger) {
            elementTotals.merge(e.getCostElement(), e.getAmount(), BigDecimal::add);
            if (e.getCostRateId() != null) rateRefByEl.putIfAbsent(e.getCostElement(), e.getCostRateId());
            if (e.getOverheadAllocationRuleId() != null) ruleRefByEl.putIfAbsent(e.getCostElement(), e.getOverheadAllocationRuleId());
        }

        BigDecimal totalAmount = CostValidation.scaled(elementTotals.values().stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        BigDecimal perUnit = qtyGood.signum() > 0
                ? CostValidation.scaled(totalAmount.divide(qtyGood, 10, RoundingMode.HALF_UP))
                : BigDecimal.ZERO;

        ProductionCost pc = prodRepo.findFirstByWoIdAndStatusOrderByCostVersionDesc(wo.woId(), ProductionCostStatus.PROVISIONAL)
                .orElseGet(() -> {
                    ProductionCost created = new ProductionCost();
                    created.setWoId(wo.woId());
                    created.setWoNo(wo.woNo());
                    created.setFactoryId(wo.factoryId());
                    created.setLegalEntityId(factory.legalEntityId());
                    created.setItemId(fgItem.id());
                    created.setCostVersion(prodRepo.maxVersionForWo(wo.woId()) + 1);
                    created.setStatus(ProductionCostStatus.PROVISIONAL);
                    return created;
                });
        pc.setLotId(outLotId);
        pc.setLotNo(outLotNo);
        pc.setScope(scopeKind);
        pc.setQtyGood(qtyGood);
        pc.setBaseUom(fgItem.baseUom());
        pc.setCurrency("IDR");
        pc.setStandardRevisionId(std == null ? null : std.revisionId());
        pc.setTotalAmount(totalAmount);
        pc.setCostPerBaseUom(perUnit);
        pc.setManufacturedAt(outAt);
        pc = prodRepo.saveAndFlush(pc);

        elRepo.deleteByProductionCostId(pc.getId());
        elRepo.flush();
        for (Map.Entry<ActualCostElement, BigDecimal> entry : elementTotals.entrySet()) {
            BigDecimal amt = CostValidation.scaled(entry.getValue());
            BigDecimal amtPerBase = qtyGood.signum() > 0
                    ? CostValidation.scaled(amt.divide(qtyGood, 10, RoundingMode.HALF_UP))
                    : BigDecimal.ZERO;
            ProductionCostElement pce = new ProductionCostElement();
            pce.setProductionCostId(pc.getId());
            pce.setCostElement(entry.getKey());
            pce.setAmountTotal(amt);
            pce.setAmountPerBaseUom(amtPerBase);
            pce.setCostRateId(rateRefByEl.get(entry.getKey()));
            pce.setOverheadAllocationRuleId(ruleRefByEl.get(entry.getKey()));
            elRepo.save(pce);
        }
        elRepo.flush();

        unitRepo.deleteByProductionCostId(pc.getId());
        unitRepo.flush();
        if (scopeKind == ProductionCostScope.UNIT) {
            for (String serial : outSerials) {
                ProductionCostUnit unit = new ProductionCostUnit();
                unit.setProductionCostId(pc.getId());
                unit.setSerialNo(serial);
                unit.setUnitCost(perUnit);
                unitRepo.save(unit);
            }
            unitRepo.flush();
        }

        // 5. Evaluate completeness checklist (preserving existing WAIVED components)
        Map<CompletenessComponent, ProductionCostCompleteness> existingComp = compRepo
                .findByProductionCostIdOrderByComponentAsc(pc.getId()).stream()
                .collect(Collectors.toMap(ProductionCostCompleteness::getComponent, c -> c));
        List<ActualCostCalculation.CompletenessEval> evals = ActualCostCalculation
                .evaluateCompleteness(wo, currentLedger, !activePools.isEmpty());
        for (ActualCostCalculation.CompletenessEval ev : evals) {
            ProductionCostCompleteness row = existingComp.getOrDefault(ev.component(), new ProductionCostCompleteness());
            row.setProductionCostId(pc.getId());
            row.setComponent(ev.component());
            if (row.getState() != CompletenessState.WAIVED) {
                row.setState(ev.state());
            }
            row.setCheckedAt(clock.instant());
            compRepo.save(row);
        }
        compRepo.flush();

        ProductionCostDetailResponse detail = toDetail(pc);
        audit.record("PRODUCTION_COST_COMPUTED", "production_cost", pc.getId(), pc.getFactoryId(), null, detail);
        return detail;
    }

    ProductionCostDetailResponse waiveCompleteness(UUID productionCostId, WaiveCompletenessRequest req) {
        ProductionCost pc = findProd(productionCostId);
        support.requireFactory("COST_OVERRIDE", pc.getFactoryId());
        if (pc.getStatus() != ProductionCostStatus.PROVISIONAL) {
            throw new BusinessRuleException("Only PROVISIONAL production cost completeness can be waived");
        }
        CompletenessComponent comp = parseComponent(req.component());
        ProductionCostCompleteness row = compRepo.findByProductionCostIdAndComponent(pc.getId(), comp)
                .orElseGet(() -> {
                    ProductionCostCompleteness created = new ProductionCostCompleteness();
                    created.setProductionCostId(pc.getId());
                    created.setComponent(comp);
                    return created;
                });
        UUID actor = support.currentActor();
        row.setState(CompletenessState.WAIVED);
        row.setWaivedBy(actor);
        row.setWaiveReason(req.reason().trim());
        row.setCheckedAt(clock.instant());
        compRepo.saveAndFlush(row);

        ProductionCostDetailResponse detail = toDetail(pc);
        audit.record("PRODUCTION_COST_COMPLETENESS_WAIVED", "production_cost", pc.getId(), pc.getFactoryId(),
                null, Map.of("component", comp.name(), "reason", row.getWaiveReason(), "waivedBy", String.valueOf(actor)));
        return detail;
    }

    ProductionCostDetailResponse finalizeCost(UUID productionCostId) {
        ProductionCost pc = findProd(productionCostId);
        support.requireFactory("COST_ACTUAL_FINALIZE", pc.getFactoryId());
        if (pc.getStatus() != ProductionCostStatus.PROVISIONAL) {
            throw new BusinessRuleException("Only PROVISIONAL production cost can be finalized (current: " + pc.getStatus() + ")");
        }
        WorkOrderCostPort.WoCostSnapshot wo = requireWo(pc.getWoId());
        if (!CLOSED_WO_STATUSES.contains(wo.status())) {
            throw new BusinessRuleException("Work order must be COMPLETED or CLOSED before finalizing cost (current: " + wo.status() + ")");
        }
        if (pc.getQtyGood().signum() <= 0) {
            throw new BusinessRuleException("Production cost requires positive good output quantity before finalizing");
        }
        List<ProductionCostCompleteness> checklist = compRepo.findByProductionCostIdOrderByComponentAsc(pc.getId());
        if (checklist.isEmpty()) {
            throw new BusinessRuleException("Completeness checklist has not been evaluated");
        }
        List<String> pending = checklist.stream()
                .filter(c -> c.getState() == CompletenessState.PENDING)
                .map(c -> c.getComponent().name())
                .toList();
        if (!pending.isEmpty()) {
            throw new BusinessRuleException("Cannot finalize with pending completeness components: " + String.join(", ", pending));
        }

        List<ProductionCostElement> elements = elRepo.findByProductionCostIdOrderByCostElementAsc(pc.getId());
        List<ProductionCostUnit> units = unitRepo.findByProductionCostIdOrderBySerialNoAsc(pc.getId());
        String hash = ActualCostCalculation.hashProductionCost(
                pc.getWoId(), pc.getFactoryId(), pc.getLegalEntityId(), pc.getItemId(), pc.getLotId(),
                pc.getScope(), pc.getQtyGood(), pc.getCurrency(), pc.getStandardRevisionId(),
                pc.getCostVersion(), pc.getTotalAmount(), pc.getCostPerBaseUom(), elements, units);

        Instant now = clock.instant();
        UUID actor = support.currentActor();
        pc.setContentHash(hash);
        pc.setFinalizedAt(now);
        pc.setFinalizedBy(actor);
        pc.setPublishedAt(now);
        pc.setStatus(ProductionCostStatus.FINAL);
        pc = prodRepo.saveAndFlush(pc);

        // Compute & persist variances vs effective standard revision
        BigDecimal varianceTotal = BigDecimal.ZERO;
        if (pc.getStandardRevisionId() != null) {
            LocalDate costDate = LocalDate.ofInstant(pc.getManufacturedAt() != null ? pc.getManufacturedAt() : now, ZoneOffset.UTC);
            StandardCostQuery.EffectiveStandard std = standardQuery
                    .effectiveStandard(pc.getItemId(), pc.getFactoryId(), costDate).orElse(null);
            if (std != null) {
                Map<ActualCostElement, BigDecimal> actualTotals = elements.stream()
                        .collect(Collectors.toMap(ProductionCostElement::getCostElement, ProductionCostElement::getAmountTotal, BigDecimal::add));
                List<CostLedgerEntry> ledger = ledgerRepo.findByWoIdOrderByOccurredAtAsc(pc.getWoId());
                List<ActualCostCalculation.VarianceRow> vars = ActualCostCalculation.computeVariances(
                        std, pc.getQtyGood(), ledger, actualTotals);
                varRepo.deleteByProductionCostId(pc.getId());
                varRepo.flush();
                for (ActualCostCalculation.VarianceRow vr : vars) {
                    ProductionVariance pv = new ProductionVariance();
                    pv.setProductionCostId(pc.getId());
                    pv.setStandardRevisionId(pc.getStandardRevisionId());
                    pv.setCostElement(vr.element());
                    pv.setVarianceType(vr.type());
                    pv.setStandardAmount(vr.standardAmount());
                    pv.setActualAmount(vr.actualAmount());
                    pv.setVarianceAmount(vr.varianceAmount());
                    pv.setFavourable(vr.favourable());
                    varRepo.save(pv);
                    varianceTotal = varianceTotal.add(vr.varianceAmount());
                }
                varRepo.flush();
            }
        }

        publishProductionOutbox(pc, elements, units, varianceTotal, "pms.cost.production_finalized", null, null);
        ProductionCostDetailResponse detail = toDetail(pc);
        audit.record("PRODUCTION_COST_FINALIZED", "production_cost", pc.getId(), pc.getFactoryId(), null, detail);
        return detail;
    }

    // ------------------------------------------------------------ Post-Finalization Adjustments
    @Transactional(readOnly = true)
    List<CostAdjustmentResponse> listAdjustments(UUID factoryId, UUID productionCostId) {
        if (productionCostId != null) {
            ProductionCost pc = findProd(productionCostId);
            support.requireFactory("COST_VIEW", pc.getFactoryId());
            return adjRepo.findByProductionCostIdOrderByCreatedAtDesc(productionCostId).stream()
                    .map(this::toAdjDto)
                    .toList();
        }
        Set<UUID> readable = support.readableFactories(factoryId);
        if (readable.isEmpty()) {
            return List.of();
        }
        return adjRepo.findByFactoryIdInOrderByCreatedAtDesc(readable).stream()
                .map(this::toAdjDto)
                .toList();
    }

    CostAdjustmentResponse createAdjustment(UUID productionCostId, CostAdjustmentCreateRequest req) {
        ProductionCost pc = findProd(productionCostId);
        support.requireFactory("COST_ADJUST", pc.getFactoryId());
        if (pc.getStatus() != ProductionCostStatus.FINAL) {
            throw new BusinessRuleException("Post-finalization adjustment requires a FINAL production cost (current: " + pc.getStatus() + ")");
        }
        Map<ActualCostElement, BigDecimal> deltas = parseDeltas(req.elementDeltas());
        Map<ActualCostElement, BigDecimal> currentTotals = elRepo.findByProductionCostIdOrderByCostElementAsc(pc.getId())
                .stream().collect(Collectors.toMap(ProductionCostElement::getCostElement, ProductionCostElement::getAmountTotal));
        Map<ActualCostElement, BigDecimal> merged = new EnumMap<>(ActualCostElement.class);
        merged.putAll(currentTotals);
        deltas.forEach((k, v) -> merged.merge(k, v, BigDecimal::add));
        for (Map.Entry<ActualCostElement, BigDecimal> e : merged.entrySet()) {
            if (e.getValue().signum() < 0) {
                throw new BusinessRuleException("Adjustment makes element " + e.getKey() + " negative");
            }
        }

        CostAdjustment adj = new CostAdjustment();
        adj.setProductionCostId(pc.getId());
        adj.setFactoryId(pc.getFactoryId());
        adj.setStatus(CostAdjustmentStatus.DRAFT);
        adj.setReasonCode(req.reasonCode().trim().toUpperCase(Locale.ROOT));
        adj.setReasonText(req.reasonText().trim());
        Map<String, BigDecimal> canonicalDeltas = new LinkedHashMap<>();
        deltas.forEach((k, v) -> canonicalDeltas.put(k.name(), CostValidation.scaled(v)));
        adj.setElementDeltas(json.writeValueAsString(canonicalDeltas));
        adj = adjRepo.saveAndFlush(adj);

        CostAdjustmentResponse res = toAdjDto(adj);
        audit.record("COST_ADJUSTMENT_CREATED", "cost_adjustment", adj.getId(), adj.getFactoryId(), null, res);
        return res;
    }

    CostAdjustmentResponse submitAdjustment(UUID adjId) {
        CostAdjustment adj = findAdj(adjId);
        support.requireFactory("COST_ADJUST", adj.getFactoryId());
        if (adj.getStatus() != CostAdjustmentStatus.DRAFT) {
            throw new BusinessRuleException("Can only submit DRAFT adjustment (current: " + adj.getStatus() + ")");
        }
        UUID actor = support.currentActor();
        adj.setPreparedBy(actor);
        adj.setSubmittedAt(clock.instant());
        adj.setRejectionReason(null);
        adj.setStatus(CostAdjustmentStatus.SUBMITTED);
        adj = adjRepo.saveAndFlush(adj);

        CostAdjustmentResponse res = toAdjDto(adj);
        audit.record("COST_ADJUSTMENT_SUBMITTED", "cost_adjustment", adj.getId(), adj.getFactoryId(), null, res);
        events.publishEvent(new ApprovalRequestedEvent("COST_ADJUSTMENT", adj.getId(),
                adj.getReasonCode(), adj.getFactoryId(), "COST_ADJUST_APPROVE", actor));
        return res;
    }

    CostAdjustmentResponse approveAdjustment(UUID adjId) {
        CostAdjustment adj = findAdj(adjId);
        support.requireFactory("COST_ADJUST_APPROVE", adj.getFactoryId());
        if (adj.getStatus() != CostAdjustmentStatus.SUBMITTED) {
            throw new BusinessRuleException("Can only approve SUBMITTED adjustment (current: " + adj.getStatus() + ")");
        }
        UUID actor = support.currentActor();
        CostValidation.requireDifferentActors(adj.getPreparedBy(), actor, "approve");

        ProductionCost oldPc = findProd(adj.getProductionCostId());
        if (oldPc.getStatus() != ProductionCostStatus.FINAL) {
            throw new ConflictException("Target production cost is no longer FINAL");
        }

        Map<ActualCostElement, BigDecimal> deltas = parseDeltas(readDeltas(adj.getElementDeltas()));
        List<ProductionCostElement> oldElements = elRepo.findByProductionCostIdOrderByCostElementAsc(oldPc.getId());
        List<ProductionCostUnit> oldUnits = unitRepo.findByProductionCostIdOrderBySerialNoAsc(oldPc.getId());

        Map<ActualCostElement, BigDecimal> newTotals = new EnumMap<>(ActualCostElement.class);
        Map<ActualCostElement, UUID> rateRef = new EnumMap<>(ActualCostElement.class);
        Map<ActualCostElement, UUID> ruleRef = new EnumMap<>(ActualCostElement.class);
        for (ProductionCostElement e : oldElements) {
            newTotals.put(e.getCostElement(), e.getAmountTotal());
            if (e.getCostRateId() != null) rateRef.put(e.getCostElement(), e.getCostRateId());
            if (e.getOverheadAllocationRuleId() != null) ruleRef.put(e.getCostElement(), e.getOverheadAllocationRuleId());
        }
        deltas.forEach((k, v) -> newTotals.merge(k, v, BigDecimal::add));

        BigDecimal newTotalAmount = CostValidation.scaled(newTotals.values().stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        BigDecimal newPerUnit = oldPc.getQtyGood().signum() > 0
                ? CostValidation.scaled(newTotalAmount.divide(oldPc.getQtyGood(), 10, RoundingMode.HALF_UP))
                : BigDecimal.ZERO;

        int nextVer = prodRepo.maxVersionForWo(oldPc.getWoId()) + 1;
        Instant now = clock.instant();

        // Create new version initially as PROVISIONAL so child element/unit triggers accept inserts cleanly
        ProductionCost nextPc = new ProductionCost();
        nextPc.setWoId(oldPc.getWoId());
        nextPc.setWoNo(oldPc.getWoNo());
        nextPc.setFactoryId(oldPc.getFactoryId());
        nextPc.setLegalEntityId(oldPc.getLegalEntityId());
        nextPc.setItemId(oldPc.getItemId());
        nextPc.setLotId(oldPc.getLotId());
        nextPc.setLotNo(oldPc.getLotNo());
        nextPc.setScope(oldPc.getScope());
        nextPc.setQtyGood(oldPc.getQtyGood());
        nextPc.setBaseUom(oldPc.getBaseUom());
        nextPc.setCurrency(oldPc.getCurrency());
        nextPc.setStandardRevisionId(oldPc.getStandardRevisionId());
        nextPc.setCostVersion(nextVer);
        nextPc.setStatus(ProductionCostStatus.PROVISIONAL);
        nextPc.setSupersedesId(oldPc.getId());
        nextPc.setAdjustmentId(adj.getId());
        nextPc.setTotalAmount(newTotalAmount);
        nextPc.setCostPerBaseUom(newPerUnit);
        nextPc.setManufacturedAt(oldPc.getManufacturedAt());
        nextPc = prodRepo.saveAndFlush(nextPc);

        List<ProductionCostElement> savedElements = new ArrayList<>();
        for (Map.Entry<ActualCostElement, BigDecimal> entry : newTotals.entrySet()) {
            BigDecimal amt = CostValidation.scaled(entry.getValue());
            if (amt.signum() < 0) {
                throw new BusinessRuleException("Adjusted amount cannot be negative for " + entry.getKey());
            }
            ProductionCostElement el = new ProductionCostElement();
            el.setProductionCostId(nextPc.getId());
            el.setCostElement(entry.getKey());
            el.setAmountTotal(amt);
            el.setAmountPerBaseUom(oldPc.getQtyGood().signum() > 0
                    ? CostValidation.scaled(amt.divide(oldPc.getQtyGood(), 10, RoundingMode.HALF_UP))
                    : BigDecimal.ZERO);
            el.setCostRateId(rateRef.get(entry.getKey()));
            el.setOverheadAllocationRuleId(ruleRef.get(entry.getKey()));
            savedElements.add(elRepo.save(el));
        }
        elRepo.flush();

        List<ProductionCostUnit> savedUnits = new ArrayList<>();
        for (ProductionCostUnit oldUnit : oldUnits) {
            ProductionCostUnit u = new ProductionCostUnit();
            u.setProductionCostId(nextPc.getId());
            u.setSerialNo(oldUnit.getSerialNo());
            u.setUnitCost(newPerUnit);
            savedUnits.add(unitRepo.save(u));
        }
        unitRepo.flush();

        String newHash = ActualCostCalculation.hashProductionCost(
                nextPc.getWoId(), nextPc.getFactoryId(), nextPc.getLegalEntityId(), nextPc.getItemId(),
                nextPc.getLotId(), nextPc.getScope(), nextPc.getQtyGood(), nextPc.getCurrency(),
                nextPc.getStandardRevisionId(), nextPc.getCostVersion(), nextPc.getTotalAmount(),
                nextPc.getCostPerBaseUom(), savedElements, savedUnits);

        nextPc.setContentHash(newHash);
        nextPc.setFinalizedAt(now);
        nextPc.setFinalizedBy(actor);
        nextPc.setPublishedAt(now);
        nextPc.setStatus(ProductionCostStatus.FINAL);
        nextPc = prodRepo.saveAndFlush(nextPc);

        // Supersede old FINAL row (only status transitions allowed by trigger)
        oldPc.setStatus(ProductionCostStatus.SUPERSEDED);
        prodRepo.saveAndFlush(oldPc);

        // Recompute variance rows on adjusted FINAL cost
        BigDecimal varianceTotal = BigDecimal.ZERO;
        if (nextPc.getStandardRevisionId() != null) {
            LocalDate costDate = LocalDate.ofInstant(nextPc.getManufacturedAt() != null ? nextPc.getManufacturedAt() : now, ZoneOffset.UTC);
            StandardCostQuery.EffectiveStandard std = standardQuery
                    .effectiveStandard(nextPc.getItemId(), nextPc.getFactoryId(), costDate).orElse(null);
            if (std != null) {
                List<CostLedgerEntry> ledger = ledgerRepo.findByWoIdOrderByOccurredAtAsc(nextPc.getWoId());
                for (ActualCostCalculation.VarianceRow vr : ActualCostCalculation.computeVariances(
                        std, nextPc.getQtyGood(), ledger, newTotals)) {
                    ProductionVariance pv = new ProductionVariance();
                    pv.setProductionCostId(nextPc.getId());
                    pv.setStandardRevisionId(nextPc.getStandardRevisionId());
                    pv.setCostElement(vr.element());
                    pv.setVarianceType(vr.type());
                    pv.setStandardAmount(vr.standardAmount());
                    pv.setActualAmount(vr.actualAmount());
                    pv.setVarianceAmount(vr.varianceAmount());
                    pv.setFavourable(vr.favourable());
                    varRepo.save(pv);
                    varianceTotal = varianceTotal.add(vr.varianceAmount());
                }
                varRepo.flush();
            }
        }

        adj.setApprovedBy(actor);
        adj.setApprovedAt(now);
        adj.setStatus(CostAdjustmentStatus.APPROVED);
        adj.setResultingProductionCostId(nextPc.getId());
        adj.setResultingCostVersion(nextPc.getCostVersion());
        adj = adjRepo.saveAndFlush(adj);

        publishProductionOutbox(nextPc, savedElements, savedUnits, varianceTotal,
                "pms.cost.correction_published", adj, oldPc.getCostVersion());

        CostAdjustmentResponse res = toAdjDto(adj);
        audit.record("COST_ADJUSTMENT_APPROVED", "cost_adjustment", adj.getId(), adj.getFactoryId(), null, res);
        return res;
    }

    CostAdjustmentResponse rejectAdjustment(UUID adjId, RejectRequest req) {
        CostAdjustment adj = findAdj(adjId);
        support.requireFactory("COST_ADJUST_APPROVE", adj.getFactoryId());
        if (adj.getStatus() != CostAdjustmentStatus.SUBMITTED) {
            throw new BusinessRuleException("Can only reject SUBMITTED adjustment (current: " + adj.getStatus() + ")");
        }
        UUID actor = support.currentActor();
        CostValidation.requireDifferentActors(adj.getPreparedBy(), actor, "reject");

        adj.setStatus(CostAdjustmentStatus.REJECTED);
        adj.setRejectionReason(req.reason().trim());
        adj = adjRepo.saveAndFlush(adj);

        CostAdjustmentResponse res = toAdjDto(adj);
        audit.record("COST_ADJUSTMENT_REJECTED", "cost_adjustment", adj.getId(), adj.getFactoryId(), null, res);
        return res;
    }

    // ------------------------------------------------------------ Variance Report
    @Transactional(readOnly = true)
    VarianceReportResponse variances(UUID factoryId, UUID woId) {
        List<ProductionCost> finals;
        if (woId != null) {
            WorkOrderCostPort.WoCostSnapshot wo = requireWo(woId);
            support.requireFactory("COST_ANALYZE", wo.factoryId());
            finals = prodRepo.findFirstByWoIdAndStatusOrderByCostVersionDesc(woId, ProductionCostStatus.FINAL)
                    .map(List::of)
                    .orElse(List.of());
        } else {
            Set<UUID> allowed;
            if (factoryId != null) {
                support.requireFactory("COST_ANALYZE", factoryId);
                allowed = Set.of(factoryId);
            } else {
                allowed = scope.current().factoryIds("COST_ANALYZE");
            }
            if (allowed.isEmpty()) {
                return new VarianceReportResponse(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, List.of());
            }
            finals = prodRepo.findByFactoryIdInOrderByUpdatedAtDesc(allowed).stream()
                    .filter(p -> p.getStatus() == ProductionCostStatus.FINAL)
                    .toList();
        }
        if (finals.isEmpty()) {
            return new VarianceReportResponse(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, List.of());
        }
        List<ProductionVarianceResponse> rows = varRepo
                .findByProductionCostIdInOrderByCostElementAsc(finals.stream().map(ProductionCost::getId).toList())
                .stream()
                .map(ProductionCostService::toVarDto)
                .toList();

        BigDecimal stdSum = rows.stream().map(ProductionVarianceResponse::standardAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal actSum = rows.stream().map(ProductionVarianceResponse::actualAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal varSum = rows.stream().map(ProductionVarianceResponse::varianceAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new VarianceReportResponse(
                CostValidation.scaled(stdSum), CostValidation.scaled(actSum), CostValidation.scaled(varSum), rows);
    }

    // ------------------------------------------------------------ Helpers
    private void publishProductionOutbox(ProductionCost pc, List<ProductionCostElement> elements,
                                         List<ProductionCostUnit> units, BigDecimal varianceTotal,
                                         String eventType, CostAdjustment adj, Integer supersedesVersion) {
        FactoryDirectory.FactoryRef factory = factories.find(pc.getFactoryId()).orElse(null);
        ItemInfo item = items.find(pc.getItemId()).orElse(null);

        List<Map<String, Object>> elementPayload = elements.stream()
                .map(e -> Map.<String, Object>of(
                        "element", e.getCostElement().name(),
                        "amount_total", e.getAmountTotal(),
                        "amount_per_base_uom", e.getAmountPerBaseUom()))
                .toList();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("cost_ref", pc.getWoId());
        payload.put("production_cost_id", pc.getId());
        payload.put("cost_version", pc.getCostVersion());
        if (adj != null) {
            payload.put("target_type", "PRODUCTION_COST");
            payload.put("supersedes_version", supersedesVersion);
            payload.put("reason_code", adj.getReasonCode());
            payload.put("adjustment_ref", adj.getId());
            payload.put("corrected_at", pc.getFinalizedAt());
        }
        payload.put("scope", pc.getScope().name());
        payload.put("legal_entity_ref", factory == null ? null : factory.legalEntityCode());
        payload.put("factory_ref", factory == null ? null : factory.code());
        payload.put("pms_item_code", item == null ? null : item.code());
        payload.put("gtin", item == null ? null : item.gtin());
        payload.put("lot_no", pc.getLotNo());
        payload.put("manufactured_at", pc.getManufacturedAt());
        payload.put("qty_good", pc.getQtyGood());
        payload.put("base_uom", pc.getBaseUom());
        payload.put("currency", pc.getCurrency());
        payload.put("elements", elementPayload);
        payload.put("cost_per_base_uom", pc.getCostPerBaseUom());
        payload.put("standard_revision_ref", pc.getStandardRevisionId());
        if (pc.getScope() == ProductionCostScope.UNIT && !units.isEmpty()) {
            payload.put("units", units.stream()
                    .map(u -> Map.<String, Object>of("serial_no", u.getSerialNo(), "unit_cost", u.getUnitCost()))
                    .toList());
        }
        payload.put("content_hash", pc.getContentHash());
        payload.put("completeness", "COMPLETE");
        payload.put("variance_total", CostValidation.scaled(varianceTotal));

        outbox.publish(new OutboxMessage(
                UUID.randomUUID(),
                eventType,
                1,
                "PRODUCTION_COST",
                pc.getWoId(),
                pc.getCostVersion(),
                pc.getId(),
                null,
                json.writeValueAsString(payload)));
    }

    private CostLedgerEntry saveAutoLedger(UUID factoryId, UUID legalEntityId, UUID itemId, UUID lotId,
                                           UUID movementLedgerId, UUID woId, String sourceRef, BigDecimal qty,
                                           BigDecimal unitCost, ActualCostElement element, InventoryCostState state,
                                           UUID costRateId, UUID overheadRuleId, String note) {
        CostLedgerEntry entry = new CostLedgerEntry();
        entry.setOccurredAt(clock.instant());
        entry.setFactoryId(factoryId);
        entry.setLegalEntityId(legalEntityId);
        entry.setItemId(itemId);
        entry.setLotId(lotId);
        entry.setMovementLedgerId(movementLedgerId);
        entry.setWoId(woId);
        entry.setSourceRef(sourceRef);
        entry.setQty(CostValidation.scaled(qty));
        entry.setUnitCost(CostValidation.scaled(unitCost));
        entry.setAmount(CostValidation.scaled(qty.multiply(unitCost)));
        entry.setCurrency("IDR");
        entry.setCostElement(element);
        entry.setInventoryState(state);
        entry.setCostRateId(costRateId);
        entry.setOverheadAllocationRuleId(overheadRuleId);
        entry.setNote(note);
        entry.setCreatedBy(support.currentActor());
        return ledgerRepo.saveAndFlush(entry);
    }

    private BigDecimal resolveComponentUnitCost(UUID itemId, String itemCode, UUID factoryId,
                                                LocalDate costDate, Map<UUID, BigDecimal> overrides) {
        if (overrides != null && overrides.containsKey(itemId)) {
            return CostValidation.scaled(overrides.get(itemId));
        }
        return standardQuery.effectiveStandard(itemId, factoryId, costDate)
                .map(StandardCostQuery.EffectiveStandard::totalPerBaseUom)
                .orElseThrow(() -> new BusinessRuleException(
                        "Missing approved standard cost or materialUnitPrices override for component " + itemCode));
    }

    private static CostRate findBestRate(List<CostRate> rates, CostRateType type, UUID workstationId) {
        if (workstationId != null) {
            for (CostRate r : rates) {
                if (r.getRateType() == type && workstationId.equals(r.getWorkstationId())) {
                    return r;
                }
            }
        }
        for (CostRate r : rates) {
            if (r.getRateType() == type && r.getWorkstationId() == null) {
                return r;
            }
        }
        return null;
    }

    private static BigDecimal sumElementAmount(List<CostLedgerEntry> ledger, ActualCostElement el) {
        return CostValidation.scaled(ledger.stream()
                .filter(e -> e.getCostElement() == el)
                .map(CostLedgerEntry::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private void requireAnyPrepareOrFinalize(UUID factoryId) {
        if (!scope.can("COST_STD_PREPARE", factoryId) && !scope.can("COST_ACTUAL_FINALIZE", factoryId)) {
            throw new AccessDeniedException("Missing COST_STD_PREPARE or COST_ACTUAL_FINALIZE for factory " + factoryId);
        }
    }

    private WorkOrderCostPort.WoCostSnapshot requireWo(UUID woId) {
        return woPort.findWorkOrder(woId)
                .orElseThrow(() -> new NotFoundException("Work order not found: " + woId));
    }

    private ProductionCost findProd(UUID id) {
        return prodRepo.findById(id).orElseThrow(() -> new NotFoundException("Production cost not found"));
    }

    private CostAdjustment findAdj(UUID id) {
        return adjRepo.findById(id).orElseThrow(() -> new NotFoundException("Cost adjustment not found"));
    }

    private ProductionCostSummaryResponse toSummary(ProductionCost p, ItemInfo item) {
        return new ProductionCostSummaryResponse(p.getId(), p.getWoId(), p.getWoNo(), p.getFactoryId(),
                p.getLegalEntityId(), p.getItemId(), item == null ? null : item.code(), item == null ? null : item.name(),
                p.getLotId(), p.getLotNo(), p.getScope(), p.getQtyGood(), p.getBaseUom(), p.getCurrency(),
                p.getStandardRevisionId(), p.getCostVersion(), p.getStatus(), p.getSupersedesId(),
                p.getAdjustmentId(), p.getTotalAmount(), p.getCostPerBaseUom(), p.getFinalizedAt(), p.getPublishedAt());
    }

    private ProductionCostDetailResponse toDetail(ProductionCost p) {
        ItemInfo item = items.find(p.getItemId()).orElse(null);
        List<ProductionCostElementResponse> elements = elRepo.findByProductionCostIdOrderByCostElementAsc(p.getId())
                .stream()
                .map(e -> new ProductionCostElementResponse(e.getId(), e.getCostElement(), e.getAmountTotal(),
                        e.getAmountPerBaseUom(), e.getCostRateId(), e.getOverheadAllocationRuleId()))
                .toList();
        List<ProductionCostUnitResponse> units = unitRepo.findByProductionCostIdOrderBySerialNoAsc(p.getId())
                .stream()
                .map(u -> new ProductionCostUnitResponse(u.getId(), u.getSerialNo(), u.getUnitCost()))
                .toList();
        List<ProductionCostCompletenessResponse> comp = compRepo.findByProductionCostIdOrderByComponentAsc(p.getId())
                .stream()
                .map(c -> new ProductionCostCompletenessResponse(c.getId(), c.getComponent(), c.getState(),
                        c.getWaivedBy(), c.getWaiveReason(), c.getCheckedAt()))
                .toList();
        List<ProductionVarianceResponse> vars = varRepo
                .findByProductionCostIdOrderByCostElementAscVarianceTypeAsc(p.getId())
                .stream()
                .map(ProductionCostService::toVarDto)
                .toList();
        return new ProductionCostDetailResponse(p.getId(), p.getWoId(), p.getWoNo(), p.getFactoryId(),
                p.getLegalEntityId(), p.getItemId(), item == null ? null : item.code(), item == null ? null : item.name(),
                p.getLotId(), p.getLotNo(), p.getScope(), p.getQtyGood(), p.getBaseUom(), p.getCurrency(),
                p.getReportingCurrency(), p.getReportingAmount(), p.getFxRateRef(), p.getStandardRevisionId(),
                p.getCostVersion(), p.getStatus(), p.getSupersedesId(), p.getAdjustmentId(), p.getTotalAmount(),
                p.getCostPerBaseUom(), p.getContentHash(), p.getManufacturedAt(), p.getFinalizedAt(),
                p.getFinalizedBy(), p.getPublishedAt(), elements, units, comp, vars);
    }

    private CostAdjustmentResponse toAdjDto(CostAdjustment a) {
        return new CostAdjustmentResponse(a.getId(), a.getProductionCostId(), a.getFactoryId(), a.getStatus(),
                a.getReasonCode(), a.getReasonText(), readDeltas(a.getElementDeltas()), a.getPreparedBy(),
                a.getSubmittedAt(), a.getApprovedBy(), a.getApprovedAt(), a.getRejectionReason(),
                a.getResultingProductionCostId(), a.getResultingCostVersion());
    }

    @SuppressWarnings("unchecked")
    private Map<String, BigDecimal> readDeltas(String raw) {
        Map<String, Object> parsed = json.readValue(raw, Map.class);
        Map<String, BigDecimal> out = new LinkedHashMap<>();
        if (parsed != null) {
            parsed.forEach((k, v) -> out.put(k, new BigDecimal(String.valueOf(v))));
        }
        return out;
    }

    private static Map<ActualCostElement, BigDecimal> parseDeltas(Map<String, BigDecimal> raw) {
        Map<ActualCostElement, BigDecimal> map = new EnumMap<>(ActualCostElement.class);
        for (Map.Entry<String, BigDecimal> e : raw.entrySet()) {
            if (e.getValue() == null) {
                throw new BusinessRuleException("Delta cannot be null for " + e.getKey());
            }
            map.put(parseElement(e.getKey()), e.getValue());
        }
        return map;
    }

    private static CostLedgerResponse toLedgerDto(CostLedgerEntry e) {
        return new CostLedgerResponse(e.getId(), e.getOccurredAt(), e.getFactoryId(), e.getLegalEntityId(),
                e.getItemId(), e.getLotId(), e.getMovementLedgerId(), e.getWoId(), e.getSourceRef(),
                e.getQty(), e.getUnitCost(), e.getAmount(), e.getCurrency(), e.getCostElement(),
                e.getInventoryState(), e.getCostRateId(), e.getOverheadAllocationRuleId(),
                e.getNote(), e.getCreatedBy());
    }

    private static ProductionVarianceResponse toVarDto(ProductionVariance v) {
        return new ProductionVarianceResponse(v.getId(), v.getProductionCostId(), v.getStandardRevisionId(),
                v.getCostElement(), v.getVarianceType(), v.getStandardAmount(), v.getActualAmount(),
                v.getVarianceAmount(), v.isFavourable());
    }

    private static ActualCostElement parseElement(String s) {
        try {
            return ActualCostElement.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Unknown cost element: " + s);
        }
    }

    private static InventoryCostState parseState(String s) {
        try {
            return InventoryCostState.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Unknown inventory state: " + s);
        }
    }

    private static ProductionCostStatus parseProdStatus(String s) {
        try {
            return ProductionCostStatus.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Unknown production cost status: " + s);
        }
    }

    private static CompletenessComponent parseComponent(String s) {
        try {
            return CompletenessComponent.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Unknown completeness component: " + s);
        }
    }
}
