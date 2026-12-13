package com.pms.cost;

import static org.assertj.core.api.Assertions.assertThat;

import com.pms.platform.cost.WorkOrderCostPort;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ActualCostCalculationUnitTest {

    @Test
    void evaluateCompletenessDetectsPendingAndCompleteStates() {
        UUID matId = UUID.randomUUID();
        WorkOrderCostPort.WoCostSnapshot pendingWo = new WorkOrderCostPort.WoCostSnapshot(
                UUID.randomUUID(), "WO-1", UUID.randomUUID(), UUID.randomUUID(), "FG-1", "COMPLETED",
                new BigDecimal("10"), new BigDecimal("10"), Instant.now(), Instant.now(),
                List.of(new WorkOrderCostPort.WoOpFact(UUID.randomUUID(), 10, "Cut", UUID.randomUUID(), "DONE", new BigDecimal("30"), null)),
                List.of(new WorkOrderCostPort.WoMaterialFact(UUID.randomUUID(), matId, "RM-1", "KG", new BigDecimal("5"), new BigDecimal("5"), new BigDecimal("3"), BigDecimal.ZERO, BigDecimal.ZERO, false)),
                List.of());

        List<ActualCostCalculation.CompletenessEval> evals = ActualCostCalculation.evaluateCompleteness(pendingWo, List.of(), true);
        assertThat(evals).allSatisfy(e -> {
            if (e.component() == CompletenessComponent.SCRAP_RECORDED) {
                assertThat(e.state()).isEqualTo(CompletenessState.COMPLETE);
            } else {
                assertThat(e.state()).isEqualTo(CompletenessState.PENDING);
            }
        });
    }

    @Test
    void varianceCalculationComputesAllSevenVarianceTypesAndSigns() {
        UUID revId = UUID.randomUUID(), seriesId = UUID.randomUUID(), itemId = UUID.randomUUID(),
                fa = UUID.randomUUID(), le = UUID.randomUUID(), rmId = UUID.randomUUID();
        // Standard per unit: 2 KG @ 10000 = 20000 MAT; 1 hr @ 50000 = 50000 LAB; 1 hr @ 20000 = 20000 MCH; OH = 5000
        StandardCostQuery.EffectiveStandard std = new StandardCostQuery.EffectiveStandard(
                revId, seriesId, itemId, fa, le, 1, "REVISION", "MANUFACTURED", LocalDate.of(2026, 12, 13),
                "PCS", "IDR", new BigDecimal("95000"), "abc",
                List.of(
                        new StandardCostQuery.ElementView(1, "MATERIAL", rmId, null, null, null, new BigDecimal("2"), new BigDecimal("10000"), "LAST_PURCHASE", new BigDecimal("20000")),
                        new StandardCostQuery.ElementView(2, "LABOR", null, "OP-10", UUID.randomUUID(), null, new BigDecimal("1"), new BigDecimal("50000"), "RATE", new BigDecimal("50000")),
                        new StandardCostQuery.ElementView(3, "MACHINE", null, "OP-10", UUID.randomUUID(), null, new BigDecimal("1"), new BigDecimal("20000"), "RATE", new BigDecimal("20000")),
                        new StandardCostQuery.ElementView(4, "OVERHEAD", null, "POOL:UT", null, UUID.randomUUID(), new BigDecimal("1"), new BigDecimal("5000"), "OVERHEAD_RULE", new BigDecimal("5000"))
                ));

        // Good qty = 10 -> Std totals: MAT=200k (20kg), LAB=500k (10hr), MCH=200k (10hr), OH=50k
        // Actual: MAT used 22kg @ 11000 = 242k (price var +22k, usage var +20k); LAB 9hr @ 55000 = 495k (eff -50k fav, rate +45k unfav)
        // MCH = 200k, OH = 60k (spending +10k), SCRAP = 5k
        CostLedgerEntry matEntry = ledger(ActualCostElement.MATERIAL, new BigDecimal("22"), new BigDecimal("11000"), new BigDecimal("242000"));
        CostLedgerEntry labEntry = ledger(ActualCostElement.LABOR, new BigDecimal("9"), new BigDecimal("55000"), new BigDecimal("495000"));
        CostLedgerEntry mchEntry = ledger(ActualCostElement.MACHINE, new BigDecimal("10"), new BigDecimal("20000"), new BigDecimal("200000"));
        CostLedgerEntry ohEntry = ledger(ActualCostElement.OVERHEAD, new BigDecimal("10"), new BigDecimal("6000"), new BigDecimal("60000"));
        CostLedgerEntry scrapEntry = ledger(ActualCostElement.SCRAP, new BigDecimal("1"), new BigDecimal("5000"), new BigDecimal("5000"));

        Map<ActualCostElement, BigDecimal> actualTotals = Map.of(
                ActualCostElement.MATERIAL, new BigDecimal("242000"),
                ActualCostElement.LABOR, new BigDecimal("495000"),
                ActualCostElement.MACHINE, new BigDecimal("200000"),
                ActualCostElement.OVERHEAD, new BigDecimal("60000"),
                ActualCostElement.SCRAP, new BigDecimal("5000"));

        List<ActualCostCalculation.VarianceRow> vars = ActualCostCalculation.computeVariances(
                std, new BigDecimal("10"), List.of(matEntry, labEntry, mchEntry, ohEntry, scrapEntry), actualTotals);

        assertThat(vars).extracting(ActualCostCalculation.VarianceRow::type).contains(
                VarianceType.MATERIAL_PRICE,
                VarianceType.MATERIAL_USAGE,
                VarianceType.LABOR_RATE,
                VarianceType.LABOR_EFFICIENCY,
                VarianceType.OVERHEAD_SPENDING,
                VarianceType.OVERHEAD_VOLUME,
                VarianceType.SCRAP);

        ActualCostCalculation.VarianceRow labEff = vars.stream()
                .filter(v -> v.type() == VarianceType.LABOR_EFFICIENCY).findFirst().orElseThrow();
        assertThat(labEff.varianceAmount()).isEqualByComparingTo("-50000.000000");
        assertThat(labEff.favourable()).isTrue();

        ActualCostCalculation.VarianceRow scrapVar = vars.stream()
                .filter(v -> v.type() == VarianceType.SCRAP).findFirst().orElseThrow();
        assertThat(scrapVar.favourable()).isFalse();
    }

    private static CostLedgerEntry ledger(ActualCostElement el, BigDecimal qty, BigDecimal unit, BigDecimal amt) {
        CostLedgerEntry e = new CostLedgerEntry();
        e.setCostElement(el);
        e.setQty(qty);
        e.setUnitCost(unit);
        e.setAmount(amt);
        return e;
    }
}
