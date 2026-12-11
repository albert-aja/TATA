package com.pms.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.platform.web.BusinessRuleException;
import com.pms.support.PostgresIT;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class UomConversionServiceIT extends PostgresIT {

    @Autowired UomService uoms;
    @Autowired JdbcTemplate jdbc;

    private UUID item() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom) values (?, ?, 'Test item', 'RAW_MATERIAL', 'PCS')",
                id, "T" + id.toString().substring(0, 12).toUpperCase());
        return id;
    }

    private void conversion(UUID itemId, String from, String to, String factor) {
        jdbc.update("insert into item.uom_conversion(id, item_id, from_uom, to_uom, factor) values (?, ?, ?, ?, ?::numeric)",
                UUID.randomUUID(), itemId, from, to, factor);
    }

    private static void assertFactor(BigDecimal actual, String expected) {
        assertThat(actual.compareTo(new BigDecimal(expected))).as("factor %s vs %s", actual, expected).isZero();
    }

    @Test void seededGlobalConversionResolvesDirectAndInverseExactly() {
        assertFactor(uoms.factor(null, "KG", "G"), "1000");
        assertFactor(uoms.factor(null, "G", "KG"), "0.001");
    }

    @Test void sameUnitIsOne() {
        assertFactor(uoms.factor(null, "PCS", "PCS"), "1");
    }

    @Test void itemSpecificConversionAppliesOnlyToThatItem() {
        UUID x = item(), y = item();
        conversion(x, "CTN", "PCS", "12");
        assertFactor(uoms.factor(x, "CTN", "PCS"), "12");
        assertFactor(uoms.factor(x, "PCS", "CTN"), "0.083333333333333333");
        assertThatThrownBy(() -> uoms.factor(y, "CTN", "PCS")).isInstanceOf(BusinessRuleException.class);
    }

    @Test void itemSpecificConversionOverridesTheGlobalOneForThatItemOnly() {
        UUID x = item(), y = item();
        conversion(x, "KG", "G", "999");
        assertFactor(uoms.factor(x, "KG", "G"), "999");
        assertFactor(uoms.factor(y, "KG", "G"), "1000");
    }

    @Test void convertingAQuantityBackThroughTheInverseIsExact() {
        UUID x = item();
        conversion(x, "CTN", "PCS", "12");
        assertThat(uoms.convert(x, new BigDecimal("12"), "PCS", "CTN", 6).compareTo(new BigDecimal("1"))).isZero();
        assertThat(uoms.convert(x, new BigDecimal("36"), "PCS", "CTN", 6).compareTo(new BigDecimal("3"))).isZero();
        assertThat(uoms.convert(x, new BigDecimal("3"), "CTN", "PCS", 6).compareTo(new BigDecimal("36"))).isZero();
        assertThat(uoms.convert(null, new BigDecimal("2.5"), "KG", "G", 3).compareTo(new BigDecimal("2500"))).isZero();
        assertThat(uoms.convert(null, new BigDecimal("500"), "G", "KG", 3).compareTo(new BigDecimal("0.5"))).isZero();
    }

    @Test void aHugeFactorStillHasANonZeroInverse() {
        jdbc.update("insert into item.uom(code, name, dimension) values ('TNX','Tonne x','MASS') on conflict do nothing");
        jdbc.update("insert into item.uom(code, name, dimension) values ('MGX','Milligram x','MASS') on conflict do nothing");
        jdbc.update("insert into item.uom_conversion(id, item_id, from_uom, to_uom, factor) values (?, null, 'TNX', 'MGX', 1000000000)", UUID.randomUUID());
        assertThat(uoms.factor(null, "MGX", "TNX").signum()).isPositive();
        assertThat(uoms.convert(null, new BigDecimal("1000000000"), "MGX", "TNX", 6).compareTo(BigDecimal.ONE)).isZero();
    }

    @Test void unknownPairIsRejected() {
        assertThatThrownBy(() -> uoms.factor(null, "KG", "L")).isInstanceOf(BusinessRuleException.class);
    }
}
