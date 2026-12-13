package com.pms.cost;

import com.pms.bom.BomQuery;
import com.pms.item.ItemInfo;
import com.pms.platform.web.BusinessRuleException;
import com.pms.routing.RoutingQuery;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Pure domain rules, hashing, and standard-cost roll-up calculation (ADR-018). */
final class CostValidation {

    static final int SCALE = 6;
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal SIXTY = new BigDecimal("60");

    private CostValidation() { }

    static String requireCurrencyIdr(String raw) {
        String code = raw == null || raw.isBlank() ? "IDR" : raw.trim().toUpperCase(Locale.ROOT);
        if (!"IDR".equals(code)) {
            throw new BusinessRuleException("CURRENCY_MISMATCH: Only IDR currency is supported until FX master is enabled");
        }
        return code;
    }

    static void requireDifferentActors(UUID preparedBy, UUID approverId, String action) {
        if (preparedBy != null && preparedBy.equals(approverId)) {
            throw new BusinessRuleException("Maker-checker violation: preparer cannot " + action + " their own submission");
        }
    }

    static void requireStatus(CostLifecycleStatus actual, CostLifecycleStatus expected, String action) {
        if (actual != expected) {
            throw new BusinessRuleException("Cannot " + action + " from status " + actual + " (expected " + expected + ")");
        }
    }

    static BigDecimal scaled(BigDecimal v) {
        return v.setScale(SCALE, RoundingMode.HALF_UP);
    }

    static String hashCostRate(UUID factoryId, UUID legalEntityId, CostRateType type, UUID workstationId,
                               BigDecimal ratePerHour, String currency, LocalDate effectiveFrom) {
        return sha256Hex(String.join("|",
                "COST_RATE",
                String.valueOf(factoryId),
                String.valueOf(legalEntityId),
                type.name(),
                workstationId == null ? "-" : workstationId.toString(),
                scaled(ratePerHour).toPlainString(),
                currency,
                effectiveFrom.toString()));
    }

    static String hashOverheadRule(UUID poolId, int ruleNo, OverheadAllocationBasis basis, BigDecimal ratePerBasisUnit,
                                   String currency, LocalDate effectiveFrom) {
        return sha256Hex(String.join("|",
                "OVERHEAD_RULE",
                String.valueOf(poolId),
                Integer.toString(ruleNo),
                basis.name(),
                scaled(ratePerBasisUnit).toPlainString(),
                currency,
                effectiveFrom.toString()));
    }

    static String hashStandardRevision(UUID seriesId, int revisionNo, StandardRevisionKind kind, CostingBasis basis,
                                       UUID correctsRevisionId, LocalDate effectiveFrom, UUID bomVersionId,
                                       UUID routingVersionId, BigDecimal lotSizeBasis, BigDecimal totalPerBaseUom,
                                       List<ComputedElement> elements) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.join("|",
                "STANDARD_REVISION",
                String.valueOf(seriesId),
                Integer.toString(revisionNo),
                kind.name(),
                basis.name(),
                correctsRevisionId == null ? "-" : correctsRevisionId.toString(),
                effectiveFrom.toString(),
                bomVersionId == null ? "-" : bomVersionId.toString(),
                routingVersionId == null ? "-" : routingVersionId.toString(),
                lotSizeBasis.setScale(4, RoundingMode.HALF_UP).toPlainString(),
                scaled(totalPerBaseUom).toPlainString()));
        elements.stream()
                .sorted(Comparator.comparingInt(ComputedElement::lineNo))
                .forEach(e -> sb.append('\n')
                        .append(e.lineNo()).append('|')
                        .append(e.element().name()).append('|')
                        .append(e.componentItemId() == null ? "-" : e.componentItemId()).append('|')
                        .append(e.rtgOperationRef() == null ? "-" : e.rtgOperationRef()).append('|')
                        .append(e.costRateId() == null ? "-" : e.costRateId()).append('|')
                        .append(e.overheadRuleId() == null ? "-" : e.overheadRuleId()).append('|')
                        .append(scaled(e.qtyPerBase()).toPlainString()).append('|')
                        .append(scaled(e.unitPriceOrRate()).toPlainString()).append('|')
                        .append(e.priceSource().name()).append('|')
                        .append(scaled(e.amountPerBaseUom()).toPlainString()));
        return sha256Hex(sb.toString());
    }

    static String sha256Hex(String canonical) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    record ComponentPriceInput(BigDecimal unitPrice, CostPriceSource source) { }

    record EffectiveRateRef(UUID id, CostRateType rateType, UUID workstationId, BigDecimal ratePerHour) { }

    record EffectiveOverheadRef(UUID ruleId, String poolCode, OverheadAllocationBasis basis, BigDecimal ratePerBasisUnit) { }

    @FunctionalInterface
    interface UomConverter {
        BigDecimal toBaseQty(UUID itemId, BigDecimal qty, String fromUom, String targetBaseUom);
    }

    @FunctionalInterface
    interface ItemLookup {
        ItemInfo require(UUID itemId);
    }

    @FunctionalInterface
    interface ComponentStandardLookup {
        BigDecimal effectiveTotalOrNull(UUID componentItemId);
    }

    record ComputedElement(int lineNo, CostElementType element, UUID componentItemId, String rtgOperationRef,
                           UUID costRateId, UUID overheadRuleId, BigDecimal qtyPerBase, BigDecimal unitPriceOrRate,
                           CostPriceSource priceSource, BigDecimal amountPerBaseUom) { }

    record RollupResult(List<ComputedElement> elements, BigDecimal totalPerBaseUom) { }

    static RollupResult computeRollup(
            BomQuery.ApprovedBom bom,
            RoutingQuery.ApprovedRouting routing,
            BigDecimal lotSizeBasis,
            CostingBasis costingBasis,
            Map<UUID, ComponentPriceInput> manualComponentPrices,
            List<EffectiveRateRef> effectiveRates,
            List<EffectiveOverheadRef> effectiveOverheads,
            UomConverter uomConverter,
            ItemLookup itemLookup,
            ComponentStandardLookup componentStandards) {

        if (lotSizeBasis == null || lotSizeBasis.signum() <= 0) {
            throw new BusinessRuleException("lotSizeBasis must be positive");
        }
        List<ComputedElement> elements = new ArrayList<>();
        int lineNo = 1;

        BigDecimal totalMaterialCost = BigDecimal.ZERO;
        BigDecimal totalLaborHours = BigDecimal.ZERO;
        BigDecimal totalMachineHours = BigDecimal.ZERO;
        BigDecimal totalDirectLaborCost = BigDecimal.ZERO;

        BigDecimal yieldRatio = bom.yieldPct() == null || bom.yieldPct().signum() <= 0
                ? BigDecimal.ONE
                : bom.yieldPct().divide(HUNDRED, 10, RoundingMode.HALF_UP);
        BigDecimal effectiveBaseQty = bom.baseQty().multiply(yieldRatio);
        if (effectiveBaseQty.signum() <= 0) {
            throw new BusinessRuleException("BOM effective base quantity must be positive");
        }

        for (BomQuery.Line line : bom.lines()) {
            if (line.optional()) {
                continue;
            }
            ItemInfo comp = itemLookup.require(line.componentItemId());
            BigDecimal rawInCompBase = uomConverter.toBaseQty(comp.id(), line.qtyPerBase(), line.uom(), comp.baseUom());
            BigDecimal scrapFactor = BigDecimal.ONE.add((line.scrapPct() == null ? BigDecimal.ZERO : line.scrapPct())
                    .divide(HUNDRED, 10, RoundingMode.HALF_UP));
            BigDecimal qtyPerBase = scaled(rawInCompBase.multiply(scrapFactor)
                    .divide(effectiveBaseQty, 10, RoundingMode.HALF_UP));

            BigDecimal unitPrice;
            CostPriceSource source;
            BigDecimal derivedStandard = componentStandards.effectiveTotalOrNull(comp.id());
            if (derivedStandard != null) {
                unitPrice = scaled(derivedStandard);
                source = CostPriceSource.COMPONENT_STANDARD;
            } else {
                ComponentPriceInput supplied = manualComponentPrices == null ? null : manualComponentPrices.get(comp.id());
                if (supplied == null || supplied.unitPrice() == null) {
                    throw new BusinessRuleException("Missing approved component cost or price input for item " + comp.code());
                }
                if (supplied.unitPrice().signum() < 0) {
                    throw new BusinessRuleException("Component price cannot be negative for item " + comp.code());
                }
                unitPrice = scaled(supplied.unitPrice());
                source = supplied.source() == null ? CostPriceSource.MANUAL : supplied.source();
                if (source == CostPriceSource.RATE || source == CostPriceSource.OVERHEAD_RULE || source == CostPriceSource.COMPONENT_STANDARD) {
                    throw new BusinessRuleException("Invalid component price source " + source + " for item " + comp.code());
                }
            }

            BigDecimal amount = scaled(qtyPerBase.multiply(unitPrice));
            totalMaterialCost = totalMaterialCost.add(amount);
            elements.add(new ComputedElement(lineNo++, CostElementType.MATERIAL, comp.id(), null,
                    null, null, qtyPerBase, unitPrice, source, amount));
        }

        if (routing != null && !routing.operations().isEmpty()) {
            for (RoutingQuery.Operation op : routing.operations()) {
                BigDecimal setupMin = op.setupMin() == null ? BigDecimal.ZERO : op.setupMin();
                BigDecimal runMin = op.runMinPerUnit() == null ? BigDecimal.ZERO : op.runMinPerUnit();
                BigDecimal minutesPerBase = setupMin.divide(lotSizeBasis, 10, RoundingMode.HALF_UP).add(runMin);
                BigDecimal hoursPerBase = scaled(minutesPerBase.divide(SIXTY, 10, RoundingMode.HALF_UP));
                if (hoursPerBase.signum() <= 0) {
                    continue;
                }
                String opRef = "OP-" + op.seq() + ":" + op.name();
                EffectiveRateRef laborRate = findRate(effectiveRates, CostRateType.LABOR, op.workstationId());
                EffectiveRateRef machineRate = findRate(effectiveRates, CostRateType.MACHINE, op.workstationId());
                if (laborRate == null && machineRate == null) {
                    throw new BusinessRuleException("No approved LABOR or MACHINE rate effective for operation " + opRef);
                }
                if (laborRate != null) {
                    BigDecimal rate = scaled(laborRate.ratePerHour());
                    BigDecimal amount = scaled(hoursPerBase.multiply(rate));
                    totalLaborHours = totalLaborHours.add(hoursPerBase);
                    totalDirectLaborCost = totalDirectLaborCost.add(amount);
                    elements.add(new ComputedElement(lineNo++, CostElementType.LABOR, null, opRef,
                            laborRate.id(), null, hoursPerBase, rate, CostPriceSource.RATE, amount));
                }
                if (machineRate != null) {
                    BigDecimal rate = scaled(machineRate.ratePerHour());
                    BigDecimal amount = scaled(hoursPerBase.multiply(rate));
                    totalMachineHours = totalMachineHours.add(hoursPerBase);
                    elements.add(new ComputedElement(lineNo++, CostElementType.MACHINE, null, opRef,
                            machineRate.id(), null, hoursPerBase, rate, CostPriceSource.RATE, amount));
                }
            }
        } else if (costingBasis == CostingBasis.MANUFACTURED) {
            throw new BusinessRuleException("Approved routing is required for MANUFACTURED standard cost roll-up");
        }

        for (EffectiveOverheadRef oh : effectiveOverheads) {
            BigDecimal basisQty = switch (oh.basis()) {
                case LABOR_HOURS -> totalLaborHours;
                case MACHINE_HOURS -> totalMachineHours;
                case PRODUCTION_QTY -> scaled(BigDecimal.ONE);
                case DIRECT_LABOR_COST -> scaled(totalDirectLaborCost);
                case DIRECT_MATERIAL_COST -> scaled(totalMaterialCost);
            };
            BigDecimal rate = scaled(oh.ratePerBasisUnit());
            BigDecimal amount = scaled(basisQty.multiply(rate));
            elements.add(new ComputedElement(lineNo++, CostElementType.OVERHEAD, null, "POOL:" + oh.poolCode(),
                    null, oh.ruleId(), basisQty, rate, CostPriceSource.OVERHEAD_RULE, amount));
        }

        if (elements.isEmpty()) {
            throw new BusinessRuleException("Roll-up produced zero cost elements");
        }
        BigDecimal total = elements.stream()
                .map(ComputedElement::amountPerBaseUom)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new RollupResult(List.copyOf(elements), scaled(total));
    }

    private static EffectiveRateRef findRate(List<EffectiveRateRef> rates, CostRateType type, UUID workstationId) {
        if (workstationId != null) {
            for (EffectiveRateRef r : rates) {
                if (r.rateType() == type && workstationId.equals(r.workstationId())) {
                    return r;
                }
            }
        }
        for (EffectiveRateRef r : rates) {
            if (r.rateType() == type && r.workstationId() == null) {
                return r;
            }
        }
        return null;
    }
}
