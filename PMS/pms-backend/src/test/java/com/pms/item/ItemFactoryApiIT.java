package com.pms.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class ItemFactoryApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    UUID factoryA, factoryB, whA, whB, item;
    User admin, managerA, viewerA, orgViewer;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "O" + tag + "C");
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LE" + tag);
        factoryA = factory(org, le, "FA" + tag);
        factoryB = factory(org, le, "FB" + tag);
        whA = warehouse(factoryA, "WA");
        whB = warehouse(factoryB, "WB");
        item = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom) values (?, ?, 'Activation item', 'RAW_MATERIAL', 'KG')", item, "ACT" + tag);
        admin = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        managerA = TestUsers.create(jdbc, "SUPER_ADMIN", "FACTORY", factoryA);
        viewerA = TestUsers.create(jdbc, "VIEWER", "FACTORY", factoryA);
        orgViewer = TestUsers.create(jdbc, "VIEWER", "ORG", null);
    }

    private UUID factory(UUID org, UUID le, String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", id, org, le, code);
        return id;
    }

    private UUID warehouse(UUID factory, String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, ?, 'W')", id, factory, code);
        return id;
    }

    private String body(boolean active, UUID warehouse, String reorder, String safety) {
        return "{\"active\":" + active + (warehouse == null ? "" : ",\"defaultWarehouseId\":\"" + warehouse + "\"")
                + (reorder == null ? "" : ",\"reorderPoint\":" + reorder) + (safety == null ? "" : ",\"safetyStock\":" + safety) + "}";
    }

    private org.springframework.test.web.servlet.ResultActions set(User u, UUID factory, String body) throws Exception {
        return mvc.perform(put("/api/v1/factories/" + factory + "/items/" + item).header("Authorization", u.bearer()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test void factoryManagerActivatesTheItemInOwnFactoryWithADefaultWarehouse() throws Exception {
        set(managerA, factoryA, body(true, whA, "10", "5")).andExpect(status().isOk())
           .andExpect(jsonPath("$.factoryId").value(factoryA.toString())).andExpect(jsonPath("$.active").value(true))
           .andExpect(jsonPath("$.defaultWarehouseId").value(whA.toString()));
        assertThat(jdbc.queryForObject("select count(*) from audit.audit_log where action = 'ITEM_FACTORY_SET' and factory_id = ?", Integer.class, factoryA)).isEqualTo(1);
    }

    @Test void defaultWarehouseMustBelongToTheSameFactory() throws Exception {
        set(managerA, factoryA, body(true, whB, null, null)).andExpect(status().isUnprocessableEntity());
        set(managerA, factoryA, body(true, UUID.randomUUID(), null, null)).andExpect(status().isUnprocessableEntity());
        assertThat(jdbc.queryForObject("select count(*) from item.item_factory where item_id = ?", Integer.class, item)).isZero();
    }

    @Test void otherFactoriesAreInvisibleToAFactoryScopedManager() throws Exception {
        set(managerA, factoryB, body(true, whB, null, null)).andExpect(status().isNotFound());
        set(managerA, UUID.randomUUID(), body(true, null, null, null)).andExpect(status().isNotFound());
    }

    @Test void viewerCanReadButNotChangeActivation() throws Exception {
        set(viewerA, factoryA, body(true, whA, null, null)).andExpect(status().isForbidden());
        set(managerA, factoryA, body(true, whA, null, null)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/factories/" + factoryA + "/items").header("Authorization", viewerA.bearer()))
           .andExpect(status().isOk()).andExpect(jsonPath("$[*].itemId", hasItem(item.toString()))).andExpect(jsonPath("$[0].baseUom").value("KG"));
        mvc.perform(get("/api/v1/factories/" + factoryB + "/items").header("Authorization", viewerA.bearer())).andExpect(status().isNotFound());
    }

    @Test void itemFactoryListIsRestrictedToTheCallersScope() throws Exception {
        set(admin, factoryA, body(true, whA, null, null)).andExpect(status().isOk());
        set(admin, factoryB, body(true, whB, null, null)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/items/" + item + "/factories").header("Authorization", viewerA.bearer()))
           .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].factoryId").value(factoryA.toString()));
        mvc.perform(get("/api/v1/items/" + item + "/factories").header("Authorization", orgViewer.bearer()))
           .andExpect(status().isOk()).andExpect(jsonPath("$[*].factoryId", hasItem(factoryA.toString()))).andExpect(jsonPath("$[*].factoryId", hasItem(factoryB.toString())));
        mvc.perform(get("/api/v1/items/" + UUID.randomUUID() + "/factories").header("Authorization", orgViewer.bearer())).andExpect(status().isNotFound());
    }

    @Test void inactiveMasterCannotBeNewlyActivatedButAnExistingActivationCanBeSwitchedOff() throws Exception {
        set(managerA, factoryA, body(true, whA, null, null)).andExpect(status().isOk());
        jdbc.update("update item.item set status = 'INACTIVE' where id = ?", item);
        set(managerA, factoryA, body(false, whA, null, null)).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        set(managerA, factoryA, body(true, whA, null, null)).andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/v1/factories/" + factoryA + "/items").header("Authorization", viewerA.bearer()))
           .andExpect(status().isOk()).andExpect(jsonPath("$[0].itemStatus").value("INACTIVE"));
    }

    @Test void negativeThresholdsAreRejectedAndUnknownItemIs404() throws Exception {
        set(managerA, factoryA, body(true, whA, "-1", null)).andExpect(status().is4xxClientError());
        set(managerA, factoryA, body(true, whA, null, "-0.5")).andExpect(status().is4xxClientError());
        mvc.perform(put("/api/v1/factories/" + factoryA + "/items/" + UUID.randomUUID()).header("Authorization", managerA.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(body(true, null, null, null))).andExpect(status().isNotFound());
    }

    @Test void secondPutUpdatesTheSameRowInsteadOfDuplicating() throws Exception {
        set(managerA, factoryA, body(true, whA, "1", "1")).andExpect(status().isOk());
        set(managerA, factoryA, body(true, whA, "2", "1")).andExpect(status().isOk()).andExpect(jsonPath("$.reorderPoint").value(2));
        assertThat(jdbc.queryForObject("select count(*) from item.item_factory where item_id = ? and factory_id = ?", Integer.class, item, factoryA)).isEqualTo(1);
        mvc.perform(get("/api/v1/items/" + item + "/factories").header("Authorization", managerA.bearer())).andExpect(jsonPath("$[0].factoryId", not(hasItem("x"))));
    }
}
