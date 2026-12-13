package com.pms.cost;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.bom.BomQuery;
import com.pms.cost.CostValidation.ComponentPriceInput;
import com.pms.cost.CostValidation.EffectiveOverheadRef;
import com.pms.cost.CostValidation.EffectiveRateRef;
import com.pms.item.ItemInfo;
import com.pms.platform.web.BusinessRuleException;
import com.pms.routing.RoutingQuery;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CostValidationUnitTest {

    @Test
    void idrCurrencyEnforcedAndForeignRejectedWithCurrencyMismatch() {
        assertThat(CostValidation.requireCurrencyIdr(null)).isEqualTo("IDR");
        assertThat(CostValidation.requireCurrencyIdr("idr")).isEqualTo("IDR");
        assertThatThrownBy(() -> CostValidation.requireCurrencyIdr("USD"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("CURRENCY_MISMATCH");
    }

    @Test
    void makerCheckerAndLifecycleTransitionsAreEnforced() {
        UUID actor = UUID.randomUUID();
        assertThatThrownBy(() -> CostValidation.requireDifferentActors(actor, actor, "approve"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Maker-checker");
        CostValidation.requireDifferentActors(actor, UUID.randomUUID(), "approve");

        assertThatThrownBy(() -> CostValidation.requireStatus(
                CostLifecycleStatus.DRAFT, CostLifecycleStatus.SUBMITTED, "approve"))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void rollupComputesMaterialLaborMachineAndAllFiveOverheadBases() {
        UUID bomVer = UUID.randomUUID(), rtgVer = UUID.randomUUID();
        UUID compRm = UUID.randomUUID(), compSub = UUID.randomUUID();
        UUID ws1 = UUID.randomUUID(), laborId = UUID.randomUUID(), machineId = UUID.randomUUID();

        // BOM yields 2 base units at 100% yield:
        // compRm: 4 PCS, 10% scrap => 4 * 1.1 / 2 = 2.2 per base * 10000 = 22000
        // compSub (derived component standard): 2 PCS, 0% scrap => 2 / 2 = 1.0 per base * 5000 = 5000
        // Total Material = 27000
        BomQuery.ApprovedBom bom = new BomQuery.ApprovedBom(
                UUID.randomUUID(), bomVer, 1, new BigDecimal("2"), "PCS", new BigDecimal("100"),
                List.of(
                        new BomQuery.Line(1, compRm, new BigDecimal("4"), "PCS", new BigDecimal("10"), "MANUAL", false),
                        new BomQuery.Line(2, compSub, new BigDecimal("2"), "PCS", BigDecimal.ZERO, "BACKFLUSH", false),
                        new BomQuery.Line(3, compRm, new BigDecimal("99"), "PCS", BigDecimal.ZERO, "MANUAL", true) // optional ignored
                ));

        // Routing: lotSizeBasis = 10; setup=60 min => 6 min/unit; run=24 min/unit => 30 min = 0.500000 hr/unit
        // Labor @ 40000/hr => 20000; Machine @ 60000/hr => 30000
        RoutingQuery.ApprovedRouting routing = new RoutingQuery.ApprovedRouting(
                UUID.randomUUID(), rtgVer, 1,
                List.of(new RoutingQuery.Operation(UUID.randomUUID(), 10, "Assembly", "ASM",
                        new BigDecimal("60"), new BigDecimal("24"), false, ws1)));

        List<EffectiveRateRef> rates = List.of(
                new EffectiveRateRef(laborId, CostRateType.LABOR, ws1, new BigDecimal("40000")),
                new EffectiveRateRef(machineId, CostRateType.MACHINE, null, new BigDecimal("60000")));

        List<EffectiveOverheadRef> overheads = List.of(
                new EffectiveOverheadRef(UUID.randomUUID(), "OH-LBR", OverheadAllocationBasis.LABOR_HOURS, new BigDecimal("10000")), // 0.5 * 10000 = 5000
                new EffectiveOverheadRef(UUID.randomUUID(), "OH-MCH", OverheadAllocationBasis.MACHINE_HOURS, new BigDecimal("4000")), // 0.5 * 4000 = 2000
                new EffectiveOverheadRef(UUID.randomUUID(), "OH-QTY", OverheadAllocationBasis.PRODUCTION_QTY, new BigDecimal("1500")), // 1 * 1500 = 1500
                new EffectiveOverheadRef(UUID.randomUUID(), "OH-DLC", OverheadAllocationBasis.DIRECT_LABOR_COST, new BigDecimal("0.10")), // 20000 * 0.1 = 2000
                new EffectiveOverheadRef(UUID.randomUUID(), "OH-DMC", OverheadAllocationBasis.DIRECT_MATERIAL_COST, new BigDecimal("0.05")) // 27000 * 0.05 = 1350
        );

        Map<UUID, ItemInfo> items = Map.of(
                compRm, new ItemInfo(compRm, "RM-1", "Raw", "PCS", false, false, null, true, "RAW_MATERIAL"),
                compSub, new ItemInfo(compSub, "SUB-1", "Sub", "PCS", false, false, null, true, "SEMI_FINISHED"));

        CostValidation.RollupResult res = CostValidation.computeRollup(
                bom, routing, new BigDecimal("10"), CostingBasis.MANUFACTURED,
                Map.of(compRm, new ComponentPriceInput(new BigDecimal("10000"), CostPriceSource.LAST_PURCHASE)),
                rates, overheads,
                (id, q, from, to) -> q,
                items::get,
                id -> id.equals(compSub) ? new BigDecimal("5000") : null);

        // 22000 + 5000 + 20000 + 30000 + 5000 + 2000 + 1500 + 2000 + 1350 = 88850.000000
        assertThat(res.elements()).hasSize(9);
        assertThat(res.elements().get(1).priceSource()).isEqualTo(CostPriceSource.COMPONENT_STANDARD);
        assertThat(res.totalPerBaseUom()).isEqualByComparingTo("88850.000000");

        String h1 = CostValidation.hashStandardRevision(UUID.randomUUID(), 1, StandardRevisionKind.REVISION,
                CostingBasis.MANUFACTURED, null, LocalDate.of(2026, 12, 13), bomVer, rtgVer,
                new BigDecimal("10"), res.totalPerBaseUom(), res.elements());
        assertThat(h1).hasSize(64);
    }

    @Test
    void rollupRejectsMissingComponentPriceAndZeroIsNeverAssumed() {
        UUID compRm = UUID.randomUUID();
        BomQuery.ApprovedBom bom = new BomQuery.ApprovedBom(
                UUID.randomUUID(), UUID.randomUUID(), 1, BigDecimal.ONE, "PCS", new BigDecimal("100"),
                List.of(new BomQuery.Line(1, compRm, BigDecimal.ONE, "PCS", BigDecimal.ZERO, "MANUAL", false)));

        assertThatThrownBy(() -> CostValidation.computeRollup(
                bom, null, BigDecimal.ONE, CostingBasis.ASSEMBLED, Map.of(), List.of(), List.of(),
                (id, q, from, to) -> q,
                id -> new ItemInfo(compRm, "RM-MISS", "Missing", "PCS", false, false, null, true, "RAW_MATERIAL"),
                id -> null))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("RM-MISS");
    }
}
