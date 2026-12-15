package com.pms.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pms.support.PostgresIT;
import com.pms.support.TestDecoderConfig;
import com.pms.support.TestUsers;
import com.pms.support.TestUsers.User;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
class PalletApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    UUID fa, fb, wa1, wa2, wb, binA1, binA2;
    User mgrA, otherA, viewerA, whOnlyA1, mgrB;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OL" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LL" + tag);
        fa = factory(org, le, "LA" + tag);
        fb = factory(org, le, "LB" + tag);
        wa1 = warehouse(fa, "A1");
        wa2 = warehouse(fa, "A2");
        wb = warehouse(fb, "B1");
        binA1 = UUID.randomUUID();
        binA2 = UUID.randomUUID();
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'BIN1')", binA1, wa1);
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'BIN2')", binA2, wa2);
        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        otherA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        viewerA = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);
        whOnlyA1 = TestUsers.create(jdbc, "FACTORY_MANAGER", "WAREHOUSE", wa1);
        mgrB = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fb);
    }

    private UUID factory(UUID org, UUID le, String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", id, org, le, code);
        return id;
    }

    private UUID warehouse(UUID f, String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, ?, 'W')", id, f, code);
        return id;
    }

    private static String body(UUID warehouse, UUID bin) {
        return "{\"warehouseId\":\"" + warehouse + "\"" + (bin == null ? "" : ",\"binId\":\"" + bin + "\"") + "}";
    }

    private ResultActions createRaw(User u, String body, UUID key) throws Exception {
        var req = post("/api/v1/pallets").header("Authorization", u.bearer()).contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(key == null ? req : req.header("Idempotency-Key", key));
    }

    private UUID create(User u, UUID warehouse, UUID bin) throws Exception {
        String json = createRaw(u, body(warehouse, bin), null).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.replaceAll(".*?\"id\":\"([0-9a-f-]{36})\".*", "$1"));
    }

    private ResultActions act(User u, UUID id, String action) throws Exception {
        return mvc.perform(post("/api/v1/pallets/" + id + "/" + action).header("Authorization", u.bearer()));
    }

    @Test void createGeneratesAnInternalPalletCodeByDefaultAndAuditsIt() throws Exception {
        String json = createRaw(mgrA, body(wa1, binA1), null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.code", matchesPattern("PAL-[A-Z0-9]{1,10}-\\d{4}-\\d{6,}")))
                .andExpect(jsonPath("$.status").value("OPEN")).andExpect(jsonPath("$.binId").value(binA1.toString())).andExpect(jsonPath("$.duplicate").value(false))
                .andExpect(jsonPath("$.consistent").value(true)).andReturn().getResponse().getContentAsString();
        String code = json.replaceAll(".*?\"code\":\"([^\"]+)\".*", "$1");
        assertThat(code.length()).isLessThanOrEqualTo(30);
        assertThat(jdbc.queryForObject("select count(*) from audit.audit_log where action = 'PALLET_CREATED' and after_state::text like ?", Integer.class, "%" + code + "%")).isEqualTo(1);
        createRaw(mgrA, body(wa1, null), null).andExpect(status().isCreated()).andExpect(jsonPath("$.binId").doesNotExist());
    }

    @Test void theBinMustBelongToTheWarehouse() throws Exception {
        createRaw(mgrA, body(wa1, binA2), null).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("bin")));
        createRaw(mgrA, body(wa1, UUID.randomUUID()), null).andExpect(status().isUnprocessableEntity());
    }

    @Test void scopeAndPermissions() throws Exception {
        createRaw(viewerA, body(wa1, null), null).andExpect(status().isForbidden());
        createRaw(mgrB, body(wa1, null), null).andExpect(status().isNotFound());
        createRaw(whOnlyA1, body(wa2, null), null).andExpect(status().isNotFound());
        createRaw(whOnlyA1, body(wa1, null), null).andExpect(status().isCreated());
        UUID id = create(mgrA, wa1, null);
        mvc.perform(get("/api/v1/pallets/" + id).header("Authorization", viewerA.bearer())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/pallets/" + id).header("Authorization", mgrB.bearer())).andExpect(status().isNotFound());
        act(mgrB, id, "close").andExpect(status().isNotFound());
        act(viewerA, id, "close").andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/pallets").header("Authorization", mgrB.bearer())).andExpect(jsonPath("$[*].id", not(hasItem(id.toString()))));
        mvc.perform(get("/api/v1/pallets").header("Authorization", whOnlyA1.bearer())).andExpect(jsonPath("$[*].id", hasItem(id.toString())));
    }

    @Test void listFiltersByWarehouseStatusAndCode() throws Exception {
        UUID a = create(mgrA, wa1, null), b = create(mgrA, wa2, null);
        act(mgrA, b, "close").andExpect(status().isOk());
        mvc.perform(get("/api/v1/pallets").param("warehouseId", wa2.toString()).header("Authorization", mgrA.bearer())).andExpect(jsonPath("$[*].id", hasItem(b.toString()))).andExpect(jsonPath("$[*].id", not(hasItem(a.toString()))));
        mvc.perform(get("/api/v1/pallets").param("status", "CLOSED").header("Authorization", mgrA.bearer())).andExpect(jsonPath("$[*].id", hasItem(b.toString()))).andExpect(jsonPath("$[*].id", not(hasItem(a.toString()))));
        String code = jdbc.queryForObject("select code from inv.pallet where id = ?", String.class, a);
        mvc.perform(get("/api/v1/pallets").param("code", code.substring(5, 15)).header("Authorization", mgrA.bearer())).andExpect(jsonPath("$[*].id", hasItem(a.toString())));
    }

    @Test void idempotentCreateGivesOnePalletAndRefusesAForeignReuse() throws Exception {
        UUID key = UUID.randomUUID();
        createRaw(mgrA, body(wa1, binA1), key).andExpect(status().isCreated()).andExpect(jsonPath("$.duplicate").value(false));
        createRaw(mgrA, body(wa1, binA1), key).andExpect(status().isOk()).andExpect(jsonPath("$.duplicate").value(true));
        assertThat(jdbc.queryForObject("select count(*) from inv.pallet where command_id = ?", Integer.class, key)).isEqualTo(1);
        createRaw(otherA, body(wa1, binA1), key).andExpect(status().isConflict());
        createRaw(mgrA, body(wa2, null), key).andExpect(status().isConflict());
    }

    @Test void concurrentCreatesGetDistinctCodes() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            List<Future<String>> futures = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                Callable<String> c = () -> createRaw(mgrA, body(wa1, null), null).andReturn().getResponse().getContentAsString();
                futures.add(pool.submit(c));
            }
            Set<String> codes = new HashSet<>();
            for (Future<String> f : futures) codes.add(f.get().replaceAll(".*?\"code\":\"([^\"]+)\".*", "$1"));
            assertThat(codes).hasSize(6);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void closeAndReopenFollowTheRules() throws Exception {
        UUID id = create(mgrA, wa1, null);
        act(mgrA, id, "reopen").andExpect(status().isConflict());
        act(mgrA, id, "close").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLOSED"));
        act(mgrA, id, "close").andExpect(status().isConflict());
        jdbc.update("insert into inv.putaway_task(id, no, factory_id, warehouse_id, pallet_id, to_bin_id) values (?, ?, ?, ?, ?, ?)", UUID.randomUUID(), "PUT-" + id, fa, wa1, id, binA1);
        act(mgrA, id, "reopen").andExpect(status().isConflict()).andExpect(jsonPath("$.message", containsString("putaway")));
        jdbc.update("update inv.putaway_task set status = 'CANCELLED' where pallet_id = ?", id);
        act(mgrA, id, "reopen").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OPEN"));
    }
}
