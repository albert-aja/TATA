package com.pms.cost;

import com.pms.platform.cost.WorkOrderCostPort;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Pure completeness checklist evaluation, SHA-256 hashing, and variance calculation (ADR-018 §10.4–10.5). */
final class ActualCostCalculation {

    private ActualCostCalculation() { }

    record CompletenessEval(CompletenessComponent component, CompletenessState state) { }

    record VarianceRow(ActualCostElement element, VarianceType type,
                       BigDecimal standardAmount, BigDecimal actualAmount,
                       BigDecimal varianceAmount, boolean favourable) { }

    static List<CompletenessEval> evaluateCompleteness(
            WorkOrderCostPort.WoCostSnapshot wo,
            List<CostLedgerEntry> ledger,
            boolean hasActivePools) {

        boolean hasMaterialLedger = ledger.stream().anyMatch(e -> e.getCostElement() == ActualCostElement.MATERIAL);
        boolean allRequiredMatsReconciled = wo.materials().stream()
                .filter(m -> !m.optional())
                .allMatch(m -> m.issuedQty().compareTo(m.consumedQty().add(m.returnedQty()).add(m.scrappedQty())) == 0
                        && m.consumedQty().add(m.scrappedQty()).signum() > 0);
        boolean matComplete = !wo.materials().isEmpty() && allRequiredMatsReconciled && hasMaterialLedger;
        if (wo.materials().isEmpty() && hasMaterialLedger) {
            matComplete = true;
        }

        boolean opsEmpty = wo.operations().isEmpty();
        boolean allOpsTimed = opsEmpty || wo.operations().stream().allMatch(op -> op.actualMinutes() != null);
        boolean hasLaborLedger = ledger.stream().anyMatch(e -> e.getCostElement() == ActualCostElement.LABOR);
        boolean hasMachineLedger = ledger.stream().anyMatch(e -> e.getCostElement() == ActualCostElement.MACHINE);
        boolean hasOverheadLedger = ledger.stream().anyMatch(e -> e.getCostElement() == ActualCostElement.OVERHEAD);

        long scrapMovCount = wo.movements().stream().filter(m -> "SCRAP".equals(m.kind())).count();
        long scrapLedgerCount = ledger.stream().filter(e -> e.getCostElement() == ActualCostElement.SCRAP).count();
        boolean scrapComplete = scrapMovCount == 0 || scrapLedgerCount >= scrapMovCount;

        return List.of(
                new CompletenessEval(CompletenessComponent.MATERIAL_RECONCILED,
                        matComplete ? CompletenessState.COMPLETE : CompletenessState.PENDING),
                new CompletenessEval(CompletenessComponent.LABOR_POSTED,
                        (opsEmpty || (allOpsTimed && hasLaborLedger)) ? CompletenessState.COMPLETE : CompletenessState.PENDING),
                new CompletenessEval(CompletenessComponent.MACHINE_POSTED,
                        (opsEmpty || (allOpsTimed && hasMachineLedger)) ? CompletenessState.COMPLETE : CompletenessState.PENDING),
                new CompletenessEval(CompletenessComponent.OVERHEAD_ALLOCATED,
                        (!hasActivePools || hasOverheadLedger) ? CompletenessState.COMPLETE : CompletenessState.PENDING),
                new CompletenessEval(CompletenessComponent.SCRAP_RECORDED,
                        scrapComplete ? CompletenessState.COMPLETE : CompletenessState.PENDING));
    }

    static List<VarianceRow> computeVariances(
            StandardCostQuery.EffectiveStandard std,
            BigDecimal qtyGood,
            List<CostLedgerEntry> ledger,
            Map<ActualCostElement, BigDecimal> actualTotals) {

        if (std == null || qtyGood == null || qtyGood.signum() <= 0) {
            return List.of();
        }
        Map<ActualCostElement, BigDecimal> stdTotals = new EnumMap<>(ActualCostElement.class);
        Map<ActualCostElement, BigDecimal> stdQtyByEl = new EnumMap<>(ActualCostElement.class);
        for (StandardCostQuery.ElementView el : std.elements()) {
            ActualCostElement target = ActualCostElement.valueOf(el.costElement());
            BigDecimal stdAmt = CostValidation.scaled(el.amountPerBaseUom().multiply(qtyGood));
            stdTotals.merge(target, stdAmt, BigDecimal::add);
            stdQtyByEl.merge(target, CostValidation.scaled(el.qtyPerBase().multiply(qtyGood)), BigDecimal::add);
        }

        List<VarianceRow> rows = new ArrayList<>();

        // Material: split PRICE vs USAGE when ledger quantities exist, else aggregate into USAGE
        BigDecimal stdMat = CostValidation.scaled(stdTotals.getOrDefault(ActualCostElement.MATERIAL, BigDecimal.ZERO));
        BigDecimal actMat = CostValidation.scaled(actualTotals.getOrDefault(ActualCostElement.MATERIAL, BigDecimal.ZERO));
        if (stdMat.signum() > 0 || actMat.signum() > 0) {
            BigDecimal stdMatQty = stdQtyByEl.getOrDefault(ActualCostElement.MATERIAL, BigDecimal.ZERO);
            BigDecimal actMatQty = sumQty(ledger, ActualCostElement.MATERIAL);
            if (stdMatQty.signum() > 0 && actMatQty.signum() > 0) {
                BigDecimal stdAvgRate = stdMat.divide(stdMatQty, 10, RoundingMode.HALF_UP);
                BigDecimal usageStd = CostValidation.scaled(actMatQty.multiply(stdAvgRate));
                BigDecimal usageVar = CostValidation.scaled(usageStd.subtract(stdMat));
                BigDecimal priceVar = CostValidation.scaled(actMat.subtract(usageStd));
                if (priceVar.signum() != 0) {
                    rows.add(row(ActualCostElement.MATERIAL, VarianceType.MATERIAL_PRICE, usageStd, actMat, priceVar));
                }
                rows.add(row(ActualCostElement.MATERIAL, VarianceType.MATERIAL_USAGE, stdMat, usageStd, usageVar));
            } else {
                rows.add(row(ActualCostElement.MATERIAL, VarianceType.MATERIAL_USAGE, stdMat, actMat, actMat.subtract(stdMat)));
            }
        }

        // Labor: split RATE vs EFFICIENCY
        BigDecimal stdLab = CostValidation.scaled(stdTotals.getOrDefault(ActualCostElement.LABOR, BigDecimal.ZERO));
        BigDecimal actLab = CostValidation.scaled(actualTotals.getOrDefault(ActualCostElement.LABOR, BigDecimal.ZERO));
        if (stdLab.signum() > 0 || actLab.signum() > 0) {
            BigDecimal stdHrs = stdQtyByEl.getOrDefault(ActualCostElement.LABOR, BigDecimal.ZERO);
            BigDecimal actHrs = sumQty(ledger, ActualCostElement.LABOR);
            if (stdHrs.signum() > 0 && actHrs.signum() > 0) {
                BigDecimal stdRate = stdLab.divide(stdHrs, 10, RoundingMode.HALF_UP);
                BigDecimal effStd = CostValidation.scaled(actHrs.multiply(stdRate));
                BigDecimal effVar = CostValidation.scaled(effStd.subtract(stdLab));
                BigDecimal rateVar = CostValidation.scaled(actLab.subtract(effStd));
                if (rateVar.signum() != 0) {
                    rows.add(row(ActualCostElement.LABOR, VarianceType.LABOR_RATE, effStd, actLab, rateVar));
                }
                rows.add(row(ActualCostElement.LABOR, VarianceType.LABOR_EFFICIENCY, stdLab, effStd, effVar));
            } else {
                rows.add(row(ActualCostElement.LABOR, VarianceType.LABOR_EFFICIENCY, stdLab, actLab, actLab.subtract(stdLab)));
            }
        }

        // Overhead (+ Machine absorbed vs standard overhead)
        BigDecimal stdOh = CostValidation.scaled(stdTotals.getOrDefault(ActualCostElement.OVERHEAD, BigDecimal.ZERO)
                .add(stdTotals.getOrDefault(ActualCostElement.MACHINE, BigDecimal.ZERO)));
        BigDecimal actOh = CostValidation.scaled(actualTotals.getOrDefault(ActualCostElement.OVERHEAD, BigDecimal.ZERO)
                .add(actualTotals.getOrDefault(ActualCostElement.MACHINE, BigDecimal.ZERO)));
        if (stdOh.signum() > 0 || actOh.signum() > 0) {
            BigDecimal actRateSum = actualTotals.getOrDefault(ActualCostElement.OVERHEAD, BigDecimal.ZERO);
            BigDecimal stdOhOnly = stdTotals.getOrDefault(ActualCostElement.OVERHEAD, BigDecimal.ZERO);
            if (stdOhOnly.signum() > 0 && actRateSum.signum() > 0 && actOh.compareTo(stdOh) != 0) {
                rows.add(row(ActualCostElement.OVERHEAD, VarianceType.OVERHEAD_SPENDING, stdOhOnly, actRateSum,
                        actRateSum.subtract(stdOhOnly)));
                BigDecimal volStd = stdTotals.getOrDefault(ActualCostElement.MACHINE, BigDecimal.ZERO);
                BigDecimal volAct = actualTotals.getOrDefault(ActualCostElement.MACHINE, BigDecimal.ZERO);
                if (volStd.signum() > 0 || volAct.signum() > 0) {
                    rows.add(row(ActualCostElement.MACHINE, VarianceType.OVERHEAD_VOLUME, volStd, volAct, volAct.subtract(volStd)));
                }
            } else {
                rows.add(row(ActualCostElement.OVERHEAD, VarianceType.OVERHEAD_VOLUME, stdOh, actOh, actOh.subtract(stdOh)));
            }
        }

        // Scrap variance (standard allowance = 0)
        BigDecimal actScrap = CostValidation.scaled(actualTotals.getOrDefault(ActualCostElement.SCRAP, BigDecimal.ZERO));
        if (actScrap.signum() > 0) {
            rows.add(row(ActualCostElement.SCRAP, VarianceType.SCRAP, BigDecimal.ZERO, actScrap, actScrap));
        }

        return List.copyOf(rows);
    }

    static String hashProductionCost(
            UUID woId, UUID factoryId, UUID legalEntityId, UUID itemId, UUID lotId,
            ProductionCostScope scope, BigDecimal qtyGood, String currency,
            UUID standardRevisionId, int costVersion, BigDecimal totalAmount, BigDecimal costPerBaseUom,
            List<ProductionCostElement> elements, List<ProductionCostUnit> units) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.join("|",
                "PRODUCTION_COST",
                String.valueOf(woId),
                String.valueOf(factoryId),
                String.valueOf(legalEntityId),
                String.valueOf(itemId),
                lotId == null ? "-" : lotId.toString(),
                scope.name(),
                qtyGood.setScale(4, RoundingMode.HALF_UP).toPlainString(),
                currency,
                standardRevisionId == null ? "-" : standardRevisionId.toString(),
                Integer.toString(costVersion),
                CostValidation.scaled(totalAmount).toPlainString(),
                CostValidation.scaled(costPerBaseUom).toPlainString()));
        elements.stream()
                .sorted(Comparator.comparing(e -> e.getCostElement().name()))
                .forEach(e -> sb.append('\n')
                        .append(e.getCostElement().name()).append('|')
                        .append(CostValidation.scaled(e.getAmountTotal()).toPlainString()).append('|')
                        .append(CostValidation.scaled(e.getAmountPerBaseUom()).toPlainString()));
        units.stream()
                .sorted(Comparator.comparing(ProductionCostUnit::getSerialNo))
                .forEach(u -> sb.append('\n')
                        .append("UNIT|").append(u.getSerialNo()).append('|')
                        .append(CostValidation.scaled(u.getUnitCost()).toPlainString()));
        return CostValidation.sha256Hex(sb.toString());
    }

    private static BigDecimal sumQty(List<CostLedgerEntry> ledger, ActualCostElement el) {
        return CostValidation.scaled(ledger.stream()
                .filter(e -> e.getCostElement() == el)
                .map(CostLedgerEntry::getQty)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private static VarianceRow row(ActualCostElement el, VarianceType type,
                                   BigDecimal stdAmt, BigDecimal actAmt, BigDecimal varAmt) {
        BigDecimal s = CostValidation.scaled(stdAmt);
        BigDecimal a = CostValidation.scaled(actAmt);
        BigDecimal v = CostValidation.scaled(varAmt);
        return new VarianceRow(el, type, s, a, v, v.signum() <= 0);
    }
}
