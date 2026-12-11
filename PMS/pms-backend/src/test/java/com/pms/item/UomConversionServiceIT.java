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
        assertFactor(uoms.factor(x, "PCS", "CTN"), "0.083333");
        assertThatThrownBy(() -> uoms.factor(y, "CTN", "PCS")).isInstanceOf(BusinessRuleException.class);
    }

    @Test void itemSpecificConversionOverridesTheGlobalOneForThatItemOnly() {
        UUID x = item(), y = item();
        conversion(x, "KG", "G", "999");
        assertFactor(uoms.factor(x, "KG", "G"), "999");
        assertFactor(uoms.factor(y, "KG", "G"), "1000");
    }

    @Test void unknownPairIsRejected() {
        assertThatThrownBy(() -> uoms.factor(null, "KG", "L")).isInstanceOf(BusinessRuleException.class);
    }
}
