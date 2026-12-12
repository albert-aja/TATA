package com.pms.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pms.support.PostgresIT;
import com.pms.support.TestDecoderConfig;
import com.pms.support.TestUsers;
import com.pms.support.TestUsers.User;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class PalletLabelIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    UUID pallet, item;
    String code;
    User mgr, other, viewer, mgrB;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID(), fa = UUID.randomUUID(), fb = UUID.randomUUID(), w = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OB" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LB" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", fa, org, le, "BA" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", fb, org, le, "BB" + tag);
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'W1', 'W')", w, fa);
        item = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom) values (?, ?, 'Label item', 'RAW_MATERIAL', 'KG')", item, "LB" + item.toString().substring(0, 8).toUpperCase());
        pallet = UUID.randomUUID();
        code = String.format("%018d", Math.abs(pallet.getMostSignificantBits() % 1_000_000_000_000_000_000L));
        jdbc.update("insert into inv.pallet(id, code, factory_id, warehouse_id) values (?, ?, ?, ?)", pallet, code, fa, w);
        jdbc.update("insert into inv.pallet_content(id, pallet_id, item_id, inventory_class, qty) values (?, ?, ?, 'RAW', 7)", UUID.randomUUID(), pallet, item);
        mgr = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        other = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        viewer = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);
        mgrB = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fb);
    }

    private ResultActions print(User u, String body, UUID key) throws Exception {
        var req = post("/api/v1/pallets/" + pallet + "/labels").header("Authorization", u.bearer());
        if (body != null) req = req.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(key == null ? req : req.header("Idempotency-Key", key));
    }

    private int logged() { return jdbc.queryForObject("select count(*) from inv.label_print_log where pallet_id = ?", Integer.class, pallet); }

    @Test void printingLogsTheRequestAndReturnsTheLabelPayload() throws Exception {
        print(mgr, "{\"copies\":3}", null).andExpect(status().isCreated()).andExpect(jsonPath("$.code").value(code)).andExpect(jsonPath("$.barcodeText").value("(00)" + code))
            .andExpect(jsonPath("$.copies").value(3)).andExpect(jsonPath("$.format").value("SSCC")).andExpect(jsonPath("$.lines", hasSize(1))).andExpect(jsonPath("$.lines[0].qty").value(7))
            .andExpect(jsonPath("$.lines[0].uom").value("KG")).andExpect(jsonPath("$.duplicate").value(false));
        assertThat(logged()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select label_printed_at is not null from inv.pallet where id = ?", Boolean.class, pallet)).isTrue();
        print(mgr, null, null).andExpect(status().isCreated()).andExpect(jsonPath("$.copies").value(1));   // defaults: 1 copy, SSCC
        assertThat(logged()).isEqualTo(2);
    }

    @Test void copiesAndFormatAreValidated() throws Exception {
        print(mgr, "{\"copies\":0}", null).andExpect(status().isBadRequest());
        print(mgr, "{\"copies\":21}", null).andExpect(status().isBadRequest());
        print(mgr, "{\"format\":\"QR\"}", null).andExpect(status().isBadRequest());
        assertThat(logged()).isZero();
    }

    @Test void sameKeyTwiceLogsOnce() throws Exception {
        UUID key = UUID.randomUUID();
        print(mgr, "{\"copies\":2}", key).andExpect(status().isCreated()).andExpect(jsonPath("$.duplicate").value(false));
        print(mgr, "{\"copies\":2}", key).andExpect(status().isOk()).andExpect(jsonPath("$.duplicate").value(true)).andExpect(jsonPath("$.copies").value(2));
        assertThat(logged()).isEqualTo(1);
        print(other, "{\"copies\":2}", key).andExpect(status().isConflict());
        print(mgr, "{\"copies\":5}", key).andExpect(status().isConflict());
    }

    @Test void scopeAndPermissions() throws Exception {
        print(viewer, null, null).andExpect(status().isForbidden());
        print(mgrB, null, null).andExpect(status().isNotFound());
        assertThat(logged()).isZero();
    }
}
