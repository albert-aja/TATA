package com.pms.cost;

import com.pms.bom.BomQuery;
import com.pms.item.ItemInfo;
import com.pms.item.ItemQuery;
import com.pms.item.UomService;
import com.pms.platform.audit.AuditService;
import com.pms.platform.events.ApprovalRequestedEvent;
import com.pms.platform.integration.OutboxMessage;
import com.pms.platform.integration.OutboxService;
import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.NotFoundException;
import com.pms.routing.RoutingQuery;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@Transactional
class StandardCostService implements StandardCostQuery {

    private final StandardCostSeriesRepository seriesRepo;
    private final StandardCostRevisionRepository revRepo;
    private final StandardCostElementRepository elRepo;
    private final CostRateRepository rateRepo;
    private final OverheadPoolRepository poolRepo;
    private final OverheadAllocationRuleRepository ruleRepo;
    private final ItemQuery items;
    private final UomService uoms;
    private final BomQuery boms;
    private final RoutingQuery routings;
    private final FactoryDirectory factories;
    private final CostSupportService support;
    private final OutboxService outbox;
    private final AuditService audit;
    private final ApplicationEventPublisher events;
    private final JsonMapper json;
    private final Clock clock;

    StandardCostService(StandardCostSeriesRepository seriesRepo, StandardCostRevisionRepository revRepo,
                        StandardCostElementRepository elRepo, CostRateRepository rateRepo,
                        OverheadPoolRepository poolRepo, OverheadAllocationRuleRepository ruleRepo,
                        ItemQuery items, UomService uoms, BomQuery boms, RoutingQuery routings,
                        FactoryDirectory factories, CostSupportService support, OutboxService outbox,
                        AuditService audit, ApplicationEventPublisher events, JsonMapper json, Clock clock) {
        this.seriesRepo = seriesRepo;
        this.revRepo = revRepo;
        this.elRepo = elRepo;
        this.rateRepo = rateRepo;
        this.poolRepo = poolRepo;
        this.ruleRepo = ruleRepo;
        this.items = items;
        this.uoms = uoms;
        this.boms = boms;
        this.routings = routings;
        this.factories = factories;
        this.support = support;
        this.outbox = outbox;
        this.audit = audit;
        this.events = events;
        this.json = json;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    List<StandardCostSummaryResponse> list(UUID factoryId, UUID itemId, String status) {
        Set<UUID> readable = support.readableFactories(factoryId);
        if (readable.isEmpty()) {
            return List.of();
        }
        Map<UUID, StandardCostSeries> seriesById = seriesRepo.findByFactoryIdIn(readable).stream()
                .filter(s -> itemId == null || s.getItemId().equals(itemId))
                .collect(Collectors.toMap(StandardCostSeries::getId, s -> s));
        if (seriesById.isEmpty()) {
            return List.of();
        }
        CostLifecycleStatus statusFilter = status == null || status.isBlank() ? null : parseStatus(status);
        return revRepo.findBySeriesIdInOrderByEffectiveFromDescRevisionNoDesc(seriesById.keySet()).stream()
                .filter(r -> statusFilter == null || r.getStatus() == statusFilter)
                .map(r -> {
                    StandardCostSeries s = seriesById.get(r.getSeriesId());
                    ItemInfo item = items.find(s.getItemId()).orElse(null);
                    return toSummary(r, s, item);
                })
                .toList();
    }

    @Transactional(readOnly = true)
    StandardCostDetailResponse get(UUID revisionId) {
        StandardCostRevision rev = findRevision(revisionId);
        StandardCostSeries series = findSeries(rev.getSeriesId());
        support.requireFactory("COST_VIEW", series.getFactoryId());
        return toDetail(rev, series);
    }

    @Transactional(readOnly = true)
    StandardCostDetailResponse effectiveDetail(UUID factoryId, UUID itemId, LocalDate asOf) {
        support.requireFactory("COST_VIEW", factoryId);
        LocalDate date = asOf == null ? LocalDate.now(clock) : asOf;
        StandardCostSeries series = seriesRepo.findByItemIdAndFactoryId(itemId, factoryId)
                .orElseThrow(() -> new NotFoundException("No standard cost series for item " + itemId + " in factory " + factoryId));
        StandardCostRevision rev = revRepo.findEffectiveCandidates(series.getId(), date).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("No effective standard cost on " + date));
        return toDetail(rev, series);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<EffectiveStandard> effectiveStandard(UUID itemId, UUID factoryId, LocalDate asOf) {
        LocalDate date = asOf == null ? LocalDate.now(clock) : asOf;
        return seriesRepo.findByItemIdAndFactoryId(itemId, factoryId)
                .flatMap(series -> revRepo.findEffectiveCandidates(series.getId(), date).stream().findFirst()
                        .map(rev -> {
                            List<ElementView> elements = elRepo.findByRevisionIdOrderByLineNoAsc(rev.getId()).stream()
                                    .map(e -> new ElementView(e.getLineNo(), e.getCostElement().name(),
                                            e.getComponentItemId(), e.getRtgOperationRef(), e.getCostRateId(),
                                            e.getOverheadAllocationRuleId(), e.getQtyPerBase(), e.getUnitPriceOrRate(),
                                            e.getPriceSource().name(), e.getAmountPerBaseUom()))
                                    .toList();
                            return new EffectiveStandard(rev.getId(), series.getId(), series.getItemId(),
                                    series.getFactoryId(), series.getLegalEntityId(), rev.getRevisionNo(),
                                    rev.getKind().name(), rev.getCostingBasis().name(), rev.getEffectiveFrom(),
                                    series.getBaseUom(), series.getCurrency(), rev.getTotalPerBaseUom(),
                                    rev.getContentHash(), elements);
                        }));
    }

    StandardCostDetailResponse createManual(StandardCostRevisionRequest req) {
        support.requireFactory("COST_STD_PREPARE", req.factoryId());
        ItemInfo item = items.find(req.itemId())
                .orElseThrow(() -> new NotFoundException("Item not found: " + req.itemId()));
        StandardCostSeries series = getOrCreateSeries(req.factoryId(), item, req.currency());
        StandardRevisionKind kind = req.kind() == null || req.kind().isBlank()
                ? StandardRevisionKind.REVISION
                : parseKind(req.kind());
        CostingBasis basis = req.costingBasis() == null || req.costingBasis().isBlank()
                ? CostingBasis.MANUFACTURED
                : parseBasis(req.costingBasis());
        if (kind == StandardRevisionKind.CORRECTION) {
            if (req.correctsRevisionId() == null) {
                throw new BusinessRuleException("Correction revision requires correctsRevisionId");
            }
            StandardCostRevision target = findRevision(req.correctsRevisionId());
            if (!target.getSeriesId().equals(series.getId()) || target.getStatus() == CostLifecycleStatus.DRAFT) {
                throw new BusinessRuleException("correctsRevisionId must reference a submitted/approved revision in the same series");
            }
            if (req.reason() == null || req.reason().isBlank()) {
                throw new BusinessRuleException("Correction revision requires a reason");
            }
        }

        List<CostValidation.ComputedElement> elements = toComputedElements(req.elements(), series.getFactoryId());
        BigDecimal total = elements.stream()
                .map(CostValidation.ComputedElement::amountPerBaseUom)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        StandardCostRevision rev = new StandardCostRevision();
        rev.setSeriesId(series.getId());
        rev.setRevisionNo(revRepo.maxRevisionNo(series.getId()) + 1);
        rev.setStatus(CostLifecycleStatus.DRAFT);
        rev.setKind(kind);
        rev.setCostingBasis(basis);
        rev.setCorrectsRevisionId(req.correctsRevisionId());
        rev.setReason(blankToNull(req.reason()));
        rev.setEffectiveFrom(req.effectiveFrom());
        rev.setLotSizeBasis(req.lotSizeBasis() == null ? BigDecimal.ONE : req.lotSizeBasis());
        rev.setTotalPerBaseUom(CostValidation.scaled(total));
        rev = revRepo.saveAndFlush(rev);
        saveElements(rev.getId(), elements);

        support.recordLifecycle(CostLifecycleEntityType.STANDARD_REVISION, rev.getId(), null,
                CostLifecycleStatus.DRAFT, support.currentActor(), rev.getReason());
        StandardCostDetailResponse detail = toDetail(rev, series);
        audit.record("STANDARD_COST_CREATED", "standard_cost_revision", rev.getId(), series.getFactoryId(), null, detail);
        return detail;
    }

    StandardCostDetailResponse rollupFromBom(StandardCostRollupRequest req) {
        support.requireFactory("COST_STD_PREPARE", req.factoryId());
        ItemInfo item = items.find(req.itemId())
                .orElseThrow(() -> new NotFoundException("Item not found: " + req.itemId()));
        StandardCostSeries series = getOrCreateSeries(req.factoryId(), item, req.currency());
        CostingBasis basis = req.costingBasis() == null || req.costingBasis().isBlank()
                ? CostingBasis.MANUFACTURED
                : parseBasis(req.costingBasis());

        BomQuery.ApprovedBom bom = boms.currentApproved(item.id())
                .orElseThrow(() -> new BusinessRuleException("No approved BOM found for item " + item.code()));
        RoutingQuery.ApprovedRouting routing = routings.currentApproved(item.id(), req.factoryId()).orElse(null);

        LocalDate asOf = req.effectiveFrom();
        List<CostValidation.EffectiveRateRef> effectiveRates = rateRepo
                .findAllEffectiveCandidatesForFactory(req.factoryId(), asOf).stream()
                .map(r -> new CostValidation.EffectiveRateRef(r.getId(), r.getRateType(), r.getWorkstationId(), r.getRatePerHour()))
                .toList();

        List<OverheadPool> activePools = poolRepo.findByFactoryIdAndActiveTrueOrderByCodeAsc(req.factoryId());
        List<CostValidation.EffectiveOverheadRef> effectiveOverheads = new ArrayList<>();
        for (OverheadPool pool : activePools) {
            ruleRepo.findEffectiveCandidates(pool.getId(), asOf).stream().findFirst().ifPresent(rule ->
                    effectiveOverheads.add(new CostValidation.EffectiveOverheadRef(
                            rule.getId(), pool.getCode(), rule.getAllocationBasis(), rule.getRatePerBasisUnit())));
        }

        Map<UUID, CostValidation.ComponentPriceInput> overrides = req.componentPrices() == null ? Map.of()
                : req.componentPrices().entrySet().stream().collect(Collectors.toMap(
                Map.Entry::getKey,
                e -> new CostValidation.ComponentPriceInput(
                        e.getValue().unitPrice(),
                        e.getValue().priceSource() == null || e.getValue().priceSource().isBlank()
                                ? CostPriceSource.MANUAL
                                : parsePriceSource(e.getValue().priceSource()))));

        CostValidation.RollupResult rollup = CostValidation.computeRollup(
                bom,
                routing,
                req.lotSizeBasis(),
                basis,
                overrides,
                effectiveRates,
                effectiveOverheads,
                (compId, qty, fromUom, targetBase) -> uoms.convert(compId, qty, fromUom, targetBase, CostValidation.SCALE),
                compId -> items.find(compId).orElseThrow(() -> new NotFoundException("Component item not found: " + compId)),
                compId -> effectiveStandard(compId, req.factoryId(), asOf).map(EffectiveStandard::totalPerBaseUom).orElse(null));

        StandardCostRevision rev = new StandardCostRevision();
        rev.setSeriesId(series.getId());
        rev.setRevisionNo(revRepo.maxRevisionNo(series.getId()) + 1);
        rev.setStatus(CostLifecycleStatus.DRAFT);
        rev.setKind(StandardRevisionKind.REVISION);
        rev.setCostingBasis(basis);
        rev.setReason(blankToNull(req.reason()));
        rev.setEffectiveFrom(asOf);
        rev.setBomVersionId(bom.versionId());
        rev.setRoutingVersionId(routing == null ? null : routing.versionId());
        rev.setLotSizeBasis(req.lotSizeBasis());
        rev.setTotalPerBaseUom(rollup.totalPerBaseUom());
        rev = revRepo.saveAndFlush(rev);
        saveElements(rev.getId(), rollup.elements());

        support.recordLifecycle(CostLifecycleEntityType.STANDARD_REVISION, rev.getId(), null,
                CostLifecycleStatus.DRAFT, support.currentActor(), "Rolled up from BOM v" + bom.versionNo());
        StandardCostDetailResponse detail = toDetail(rev, series);
        audit.record("STANDARD_COST_ROLLED_UP", "standard_cost_revision", rev.getId(), series.getFactoryId(), null, detail);
        return detail;
    }

    StandardCostDetailResponse updateDraft(UUID revisionId, StandardCostUpdateRequest req) {
        StandardCostRevision rev = findRevision(revisionId);
        StandardCostSeries series = findSeries(rev.getSeriesId());
        support.requireFactory("COST_STD_PREPARE", series.getFactoryId());
        CostValidation.requireStatus(rev.getStatus(), CostLifecycleStatus.DRAFT, "edit standard cost revision");

        List<CostValidation.ComputedElement> elements = toComputedElements(req.elements(), series.getFactoryId());
        BigDecimal total = elements.stream()
                .map(CostValidation.ComputedElement::amountPerBaseUom)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        rev.setEffectiveFrom(req.effectiveFrom());
        if (req.costingBasis() != null && !req.costingBasis().isBlank()) {
            rev.setCostingBasis(parseBasis(req.costingBasis()));
        }
        if (req.lotSizeBasis() != null) {
            rev.setLotSizeBasis(req.lotSizeBasis());
        }
        rev.setReason(blankToNull(req.reason()));
        rev.setTotalPerBaseUom(CostValidation.scaled(total));
        rev = revRepo.saveAndFlush(rev);

        elRepo.deleteByRevisionId(rev.getId());
        elRepo.flush();
        saveElements(rev.getId(), elements);

        StandardCostDetailResponse detail = toDetail(rev, series);
        audit.record("STANDARD_COST_UPDATED", "standard_cost_revision", rev.getId(), series.getFactoryId(), null, detail);
        return detail;
    }

    StandardCostDetailResponse submit(UUID revisionId) {
        StandardCostRevision rev = findRevision(revisionId);
        StandardCostSeries series = findSeries(rev.getSeriesId());
        support.requireFactory("COST_STD_PREPARE", series.getFactoryId());
        CostValidation.requireStatus(rev.getStatus(), CostLifecycleStatus.DRAFT, "submit standard cost revision");

        List<StandardCostElement> stored = elRepo.findByRevisionIdOrderByLineNoAsc(rev.getId());
        if (stored.isEmpty()) {
            throw new BusinessRuleException("Standard cost revision must contain at least one element before submit");
        }
        BigDecimal computedTotal = CostValidation.scaled(stored.stream()
                .map(StandardCostElement::getAmountPerBaseUom)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        rev.setTotalPerBaseUom(computedTotal);

        UUID actor = support.currentActor();
        rev.setPreparedBy(actor);
        rev.setSubmittedAt(clock.instant());
        rev.setRejectionReason(null);
        rev.setContentHash(CostValidation.hashStandardRevision(
                series.getId(), rev.getRevisionNo(), rev.getKind(), rev.getCostingBasis(),
                rev.getCorrectsRevisionId(), rev.getEffectiveFrom(), rev.getBomVersionId(),
                rev.getRoutingVersionId(), rev.getLotSizeBasis(), rev.getTotalPerBaseUom(),
                toComputedList(stored)));
        rev.setStatus(CostLifecycleStatus.SUBMITTED);
        rev = revRepo.saveAndFlush(rev);

        support.recordLifecycle(CostLifecycleEntityType.STANDARD_REVISION, rev.getId(), CostLifecycleStatus.DRAFT,
                CostLifecycleStatus.SUBMITTED, actor, null);
        StandardCostDetailResponse detail = toDetail(rev, series);
        audit.record("STANDARD_COST_SUBMITTED", "standard_cost_revision", rev.getId(), series.getFactoryId(), null, detail);

        ItemInfo item = items.find(series.getItemId()).orElse(null);
        events.publishEvent(new ApprovalRequestedEvent("STANDARD_REVISION", rev.getId(),
                (item == null ? series.getItemId().toString() : item.code()) + " rev #" + rev.getRevisionNo(),
                series.getFactoryId(), "COST_STD_APPROVE", actor));
        return detail;
    }

    StandardCostDetailResponse approve(UUID revisionId) {
        StandardCostRevision rev = findRevision(revisionId);
        StandardCostSeries series = findSeries(rev.getSeriesId());
        support.requireFactory("COST_STD_APPROVE", series.getFactoryId());
        CostValidation.requireStatus(rev.getStatus(), CostLifecycleStatus.SUBMITTED, "approve standard cost revision");
        UUID actor = support.currentActor();
        CostValidation.requireDifferentActors(rev.getPreparedBy(), actor, "approve");

        List<StandardCostElement> stored = elRepo.findByRevisionIdOrderByLineNoAsc(rev.getId());
        String expectedHash = CostValidation.hashStandardRevision(
                series.getId(), rev.getRevisionNo(), rev.getKind(), rev.getCostingBasis(),
                rev.getCorrectsRevisionId(), rev.getEffectiveFrom(), rev.getBomVersionId(),
                rev.getRoutingVersionId(), rev.getLotSizeBasis(), rev.getTotalPerBaseUom(),
                toComputedList(stored));
        if (!expectedHash.equals(rev.getContentHash())) {
            throw new BusinessRuleException("Content hash mismatch on standard cost revision " + rev.getId());
        }

        LocalDate today = LocalDate.now(clock);
        boolean activateNow = !rev.getEffectiveFrom().isAfter(today);
        if (activateNow) {
            supersedeCurrentEffective(rev, actor);
        }
        var now = clock.instant();
        rev.setApprovedBy(actor);
        rev.setApprovedAt(now);
        rev.setPublishedAt(now);
        rev.setStatus(activateNow ? CostLifecycleStatus.EFFECTIVE : CostLifecycleStatus.APPROVED);
        rev = revRepo.saveAndFlush(rev);

        if (activateNow) {
            support.recordLifecycle(CostLifecycleEntityType.STANDARD_REVISION, rev.getId(),
                    CostLifecycleStatus.SUBMITTED, CostLifecycleStatus.APPROVED, actor, null);
            support.recordLifecycle(CostLifecycleEntityType.STANDARD_REVISION, rev.getId(),
                    CostLifecycleStatus.APPROVED, CostLifecycleStatus.EFFECTIVE, actor, "Effective immediately on approval");
        } else {
            support.recordLifecycle(CostLifecycleEntityType.STANDARD_REVISION, rev.getId(),
                    CostLifecycleStatus.SUBMITTED, CostLifecycleStatus.APPROVED, actor, null);
        }

        publishStandardOutbox(series, rev, stored);
        StandardCostDetailResponse detail = toDetail(rev, series);
        audit.record("STANDARD_COST_APPROVED", "standard_cost_revision", rev.getId(), series.getFactoryId(), null, detail);
        return detail;
    }

    StandardCostDetailResponse reject(UUID revisionId, RejectRequest req) {
        StandardCostRevision rev = findRevision(revisionId);
        StandardCostSeries series = findSeries(rev.getSeriesId());
        support.requireFactory("COST_STD_APPROVE", series.getFactoryId());
        CostValidation.requireStatus(rev.getStatus(), CostLifecycleStatus.SUBMITTED, "reject standard cost revision");
        UUID actor = support.currentActor();
        CostValidation.requireDifferentActors(rev.getPreparedBy(), actor, "reject");

        rev.setStatus(CostLifecycleStatus.DRAFT);
        rev.setRejectionReason(req.reason().trim());
        rev = revRepo.saveAndFlush(rev);

        support.recordLifecycle(CostLifecycleEntityType.STANDARD_REVISION, rev.getId(), CostLifecycleStatus.SUBMITTED,
                CostLifecycleStatus.DRAFT, actor, req.reason().trim());
        StandardCostDetailResponse detail = toDetail(rev, series);
        audit.record("STANDARD_COST_REJECTED", "standard_cost_revision", rev.getId(), series.getFactoryId(), null, detail);
        return detail;
    }

    int activateDue(LocalDate today) {
        int activated = 0;
        for (StandardCostRevision rev : revRepo.findDueForActivation(today)) {
            supersedeCurrentEffective(rev, null);
            rev.setStatus(CostLifecycleStatus.EFFECTIVE);
            revRepo.saveAndFlush(rev);
            support.recordLifecycle(CostLifecycleEntityType.STANDARD_REVISION, rev.getId(),
                    CostLifecycleStatus.APPROVED, CostLifecycleStatus.EFFECTIVE, null, "Scheduled activation");
            activated++;
        }
        return activated;
    }

    private void publishStandardOutbox(StandardCostSeries series, StandardCostRevision rev,
                                       List<StandardCostElement> stored) {
        FactoryDirectory.FactoryRef factory = factories.find(series.getFactoryId()).orElse(null);
        ItemInfo item = items.find(series.getItemId()).orElse(null);
        boolean correction = rev.getKind() == StandardRevisionKind.CORRECTION;
        String eventType = correction ? "pms.cost.correction_published" : "pms.cost.standard_revision.published";

        Map<String, BigDecimal> byElement = new LinkedHashMap<>();
        for (StandardCostElement el : stored) {
            byElement.merge(el.getCostElement().name(), el.getAmountPerBaseUom(), BigDecimal::add);
        }
        List<Map<String, Object>> elementPayload = byElement.entrySet().stream()
                .map(e -> Map.<String, Object>of("element", e.getKey(), "amount_per_base_uom", e.getValue()))
                .toList();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("cost_ref", series.getId());
        payload.put("revision_id", rev.getId());
        payload.put("revision_no", rev.getRevisionNo());
        if (correction) {
            payload.put("target_type", "STANDARD_REVISION");
            payload.put("reason_code", rev.getReason());
            if (rev.getCorrectsRevisionId() != null) {
                revRepo.findById(rev.getCorrectsRevisionId())
                        .ifPresent(orig -> payload.put("supersedes_version", orig.getRevisionNo()));
            }
            payload.put("corrected_at", rev.getApprovedAt());
        }
        payload.put("legal_entity_ref", factory == null ? null : factory.legalEntityCode());
        payload.put("factory_ref", factory == null ? null : factory.code());
        payload.put("pms_item_code", item == null ? null : item.code());
        payload.put("gtin", item == null ? null : item.gtin());
        payload.put("base_uom", series.getBaseUom());
        payload.put("currency", series.getCurrency());
        payload.put("effective_from", rev.getEffectiveFrom().toString());
        payload.put("costing_basis", rev.getCostingBasis().name());
        payload.put("elements", elementPayload);
        payload.put("total_per_base_uom", rev.getTotalPerBaseUom());
        payload.put("bom_version_ref", rev.getBomVersionId());
        payload.put("routing_version_ref", rev.getRoutingVersionId());
        payload.put("content_hash", rev.getContentHash());

        outbox.publish(new OutboxMessage(
                UUID.randomUUID(),
                eventType,
                1,
                "STANDARD_COST_SERIES",
                series.getId(),
                rev.getRevisionNo(),
                rev.getId(),
                null,
                json.writeValueAsString(payload)));
    }

    private void supersedeCurrentEffective(StandardCostRevision activating, UUID actor) {
        for (StandardCostRevision old : revRepo.findBySeriesIdAndStatusOrderByEffectiveFromDescRevisionNoDesc(
                activating.getSeriesId(), CostLifecycleStatus.EFFECTIVE)) {
            if (!old.getId().equals(activating.getId()) && !old.getEffectiveFrom().isAfter(activating.getEffectiveFrom())) {
                old.setStatus(CostLifecycleStatus.SUPERSEDED);
                revRepo.saveAndFlush(old);
                support.recordLifecycle(CostLifecycleEntityType.STANDARD_REVISION, old.getId(),
                        CostLifecycleStatus.EFFECTIVE, CostLifecycleStatus.SUPERSEDED, actor,
                        "Superseded by revision #" + activating.getRevisionNo());
            }
        }
    }

    private StandardCostSeries getOrCreateSeries(UUID factoryId, ItemInfo item, String rawCurrency) {
        String currency = CostValidation.requireCurrencyIdr(rawCurrency);
        FactoryDirectory.FactoryRef factory = support.requireFactoryRef(factoryId);
        if (factory.legalEntityId() == null) {
            throw new BusinessRuleException("Factory missing legal entity");
        }
        return seriesRepo.findByItemIdAndFactoryId(item.id(), factoryId).orElseGet(() -> {
            StandardCostSeries s = new StandardCostSeries();
            s.setItemId(item.id());
            s.setFactoryId(factoryId);
            s.setLegalEntityId(factory.legalEntityId());
            s.setBaseUom(item.baseUom());
            s.setCurrency(currency);
            return seriesRepo.saveAndFlush(s);
        });
    }

    private List<CostValidation.ComputedElement> toComputedElements(
            List<StandardCostElementRequest> reqs, UUID factoryId) {
        List<CostValidation.ComputedElement> result = new ArrayList<>();
        int lineNo = 1;
        for (StandardCostElementRequest req : reqs) {
            CostElementType type = parseElementType(req.costElement());
            CostPriceSource source = parsePriceSource(req.priceSource());
            if (req.componentItemId() != null) {
                items.find(req.componentItemId())
                        .orElseThrow(() -> new NotFoundException("Component item not found: " + req.componentItemId()));
            }
            if (req.costRateId() != null) {
                CostRate r = rateRepo.findById(req.costRateId())
                        .orElseThrow(() -> new NotFoundException("Cost rate not found: " + req.costRateId()));
                if (!r.getFactoryId().equals(factoryId)) {
                    throw new BusinessRuleException("Cost rate belongs to another factory");
                }
            }
            if (req.overheadAllocationRuleId() != null) {
                OverheadAllocationRule rule = ruleRepo.findById(req.overheadAllocationRuleId())
                        .orElseThrow(() -> new NotFoundException("Overhead rule not found: " + req.overheadAllocationRuleId()));
                OverheadPool pool = poolRepo.findById(rule.getPoolId())
                        .orElseThrow(() -> new NotFoundException("Overhead pool not found"));
                if (!pool.getFactoryId().equals(factoryId)) {
                    throw new BusinessRuleException("Overhead rule belongs to another factory");
                }
            }
            BigDecimal qty = CostValidation.scaled(req.qtyPerBase());
            BigDecimal rate = CostValidation.scaled(req.unitPriceOrRate());
            BigDecimal amount = CostValidation.scaled(qty.multiply(rate));
            result.add(new CostValidation.ComputedElement(lineNo++, type, req.componentItemId(),
                    blankToNull(req.rtgOperationRef()), req.costRateId(), req.overheadAllocationRuleId(),
                    qty, rate, source, amount));
        }
        return result;
    }

    private void saveElements(UUID revisionId, List<CostValidation.ComputedElement> computed) {
        for (CostValidation.ComputedElement c : computed) {
            StandardCostElement el = new StandardCostElement();
            el.setRevisionId(revisionId);
            el.setLineNo(c.lineNo());
            el.setCostElement(c.element());
            el.setComponentItemId(c.componentItemId());
            el.setRtgOperationRef(c.rtgOperationRef());
            el.setCostRateId(c.costRateId());
            el.setOverheadAllocationRuleId(c.overheadRuleId());
            el.setQtyPerBase(c.qtyPerBase());
            el.setUnitPriceOrRate(c.unitPriceOrRate());
            el.setPriceSource(c.priceSource());
            el.setAmountPerBaseUom(c.amountPerBaseUom());
            elRepo.save(el);
        }
        elRepo.flush();
    }

    private List<CostValidation.ComputedElement> toComputedList(List<StandardCostElement> stored) {
        return stored.stream()
                .map(e -> new CostValidation.ComputedElement(e.getLineNo(), e.getCostElement(), e.getComponentItemId(),
                        e.getRtgOperationRef(), e.getCostRateId(), e.getOverheadAllocationRuleId(),
                        e.getQtyPerBase(), e.getUnitPriceOrRate(), e.getPriceSource(), e.getAmountPerBaseUom()))
                .toList();
    }

    private StandardCostSummaryResponse toSummary(StandardCostRevision r, StandardCostSeries s, ItemInfo item) {
        return new StandardCostSummaryResponse(r.getId(), s.getId(), s.getFactoryId(), s.getLegalEntityId(),
                s.getItemId(), item == null ? null : item.code(), item == null ? null : item.name(),
                s.getBaseUom(), s.getCurrency(), r.getRevisionNo(), r.getStatus(), r.getKind(),
                r.getCostingBasis(), r.getCorrectsRevisionId(), r.getReason(), r.getEffectiveFrom(),
                r.getLotSizeBasis(), r.getTotalPerBaseUom(), r.getContentHash(), r.getPreparedBy(),
                r.getSubmittedAt(), r.getApprovedBy(), r.getApprovedAt(), r.getPublishedAt(),
                r.getRejectionReason(), r.getVersion());
    }

    private StandardCostDetailResponse toDetail(StandardCostRevision r, StandardCostSeries s) {
        ItemInfo item = items.find(s.getItemId()).orElse(null);
        List<StandardCostElement> stored = elRepo.findByRevisionIdOrderByLineNoAsc(r.getId());
        List<StandardCostElementResponse> elementDtos = stored.stream().map(e -> {
            ItemInfo comp = e.getComponentItemId() == null ? null : items.find(e.getComponentItemId()).orElse(null);
            return new StandardCostElementResponse(e.getId(), e.getLineNo(), e.getCostElement(),
                    e.getComponentItemId(), comp == null ? null : comp.code(), comp == null ? null : comp.name(),
                    e.getRtgOperationRef(), e.getCostRateId(), e.getOverheadAllocationRuleId(),
                    e.getQtyPerBase(), e.getUnitPriceOrRate(), e.getPriceSource(), e.getAmountPerBaseUom());
        }).toList();
        return new StandardCostDetailResponse(r.getId(), s.getId(), s.getFactoryId(), s.getLegalEntityId(),
                s.getItemId(), item == null ? null : item.code(), item == null ? null : item.name(),
                s.getBaseUom(), s.getCurrency(), r.getRevisionNo(), r.getStatus(), r.getKind(),
                r.getCostingBasis(), r.getCorrectsRevisionId(), r.getReason(), r.getEffectiveFrom(),
                r.getBomVersionId(), r.getRoutingVersionId(), r.getLotSizeBasis(), r.getTotalPerBaseUom(),
                r.getReportingCurrency(), r.getReportingAmount(), r.getFxRateRef(), r.getContentHash(),
                r.getPreparedBy(), r.getSubmittedAt(), r.getApprovedBy(), r.getApprovedAt(),
                r.getPublishedAt(), r.getRejectionReason(), r.getVersion(), elementDtos,
                support.history(CostLifecycleEntityType.STANDARD_REVISION, r.getId()));
    }

    private StandardCostSeries findSeries(UUID seriesId) {
        return seriesRepo.findById(seriesId).orElseThrow(() -> new NotFoundException("Standard cost series not found"));
    }

    private StandardCostRevision findRevision(UUID revisionId) {
        return revRepo.findById(revisionId).orElseThrow(() -> new NotFoundException("Standard cost revision not found"));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static CostLifecycleStatus parseStatus(String s) {
        try {
            return CostLifecycleStatus.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Unknown lifecycle status: " + s);
        }
    }

    private static StandardRevisionKind parseKind(String s) {
        try {
            return StandardRevisionKind.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Unknown standard revision kind: " + s);
        }
    }

    private static CostingBasis parseBasis(String s) {
        try {
            return CostingBasis.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Unknown costing basis: " + s);
        }
    }

    private static CostElementType parseElementType(String s) {
        try {
            return CostElementType.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Unknown cost element type: " + s);
        }
    }

    private static CostPriceSource parsePriceSource(String s) {
        try {
            return CostPriceSource.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Unknown price source: " + s);
        }
    }
}
