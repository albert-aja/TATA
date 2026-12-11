package com.pms.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.springframework.test.web.servlet.MvcResult;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class ItemApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    User admin, factoryAdmin, viewer;
    String tag;

    @BeforeEach
    void fixture() {
        tag = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID(), factory = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "O" + tag + "B");
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LE" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", factory, org, le, "F" + tag);
        admin = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        factoryAdmin = TestUsers.create(jdbc, "SUPER_ADMIN", "FACTORY", factory);
        viewer = TestUsers.create(jdbc, "VIEWER", "ORG", null);
    }

    private String json(String code, String name, String kind, String baseUom, boolean lot, boolean serial, Integer shelf, String gtin) {
        return "{\"code\":\"" + code + "\",\"name\":\"" + name + "\",\"kind\":\"" + kind + "\",\"baseUom\":\"" + baseUom + "\","
                + "\"isLotTracked\":" + lot + ",\"isSerialTracked\":" + serial
                + (shelf == null ? "" : ",\"shelfLifeDays\":" + shelf) + (gtin == null ? "" : ",\"gtin\":\"" + gtin + "\"")
                + ",\"isPurchased\":true,\"isManufactured\":false,\"isSoldExternally\":false}";
    }

    private ResultActionsHolder create(String body) throws Exception {
        MvcResult r = mvc.perform(post("/api/v1/items").header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
        return new ResultActionsHolder(r);
    }

    private record ResultActionsHolder(MvcResult r) {
        int status() { return r.getResponse().getStatus(); }
        UUID id() throws Exception { return UUID.fromString(r.getResponse().getContentAsString().replaceAll(".*\"id\":\"([0-9a-f-]{36})\".*", "$1")); }
    }

    private UUID createOk(String code, String kind) throws Exception {
        ResultActionsHolder h = create(json(code, "Item " + code, kind, "KG", false, false, null, null));
        assertThat(h.status()).isEqualTo(201);
        return h.id();
    }

    private long versionOf(UUID id) { return jdbc.queryForObject("select version from item.item where id = ?", Long.class, id); }
    private String updateJson(String name, boolean lot, long version) {
        return "{\"name\":\"" + name + "\",\"isLotTracked\":" + lot + ",\"isSerialTracked\":false,\"isPurchased\":true,\"isManufactured\":false,\"isSoldExternally\":false,\"version\":" + version
                + ",\"code\":\"HACK\",\"kind\":\"FINISHED_GOOD\",\"baseUom\":\"PCS\"}";
    }

    @Test void lowerCaseCodeIsStoredUpperCaseAndDuplicatesIgnoreCase() throws Exception {
        String code = "ab-" + tag;
        mvc.perform(post("/api/v1/items").header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(json(code, "Steel", "RAW_MATERIAL", "KG", false, false, null, null)))
           .andExpect(status().isCreated()).andExpect(jsonPath("$.code").value(code.toUpperCase())).andExpect(jsonPath("$.status").value("ACTIVE"));
        mvc.perform(post("/api/v1/items").header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(json(code.toUpperCase(), "Steel 2", "RAW_MATERIAL", "KG", false, false, null, null)))
           .andExpect(status().isConflict());
    }

    @Test void invalidCodeCharactersAndUnknownReferencesAreRejected() throws Exception {
        assertThat(create(json("bad code!", "X", "RAW_MATERIAL", "KG", false, false, null, null)).status()).isEqualTo(400);
        assertThat(create(json("U" + tag, "X", "RAW_MATERIAL", "NOPE", false, false, null, null)).status()).isEqualTo(404);
        assertThat(create(json("K" + tag, "X", "NOT_A_KIND", "KG", false, false, null, null)).status()).isEqualTo(422);
        String withCategory = json("C" + tag, "X", "RAW_MATERIAL", "KG", false, false, null, null).replace("}", ",\"categoryId\":\"" + UUID.randomUUID() + "\"}");
        assertThat(create(withCategory).status()).isEqualTo(404);
    }

    @Test void shelfLifeRequiresLotTrackingAndGtinMustBeValid() throws Exception {
        assertThat(create(json("S" + tag, "X", "RAW_MATERIAL", "KG", false, false, 30, null)).status()).isEqualTo(422);
        assertThat(create(json("T" + tag, "X", "RAW_MATERIAL", "KG", true, false, 30, null)).status()).isEqualTo(201);
        assertThat(create(json("G" + tag, "X", "FINISHED_GOOD", "PCS", false, true, null, "4006381333930")).status()).isEqualTo(422);
        assertThat(create(json("H" + tag, "X", "FINISHED_GOOD", "PCS", false, true, null, "4006381333931")).status()).isEqualTo(201);
    }

    @Test void listFiltersByKindAndText() throws Exception {
        createOk("LF" + tag + "1", "RAW_MATERIAL");
        UUID fg = createOk("LF" + tag + "2", "FINISHED_GOOD");
        mvc.perform(get("/api/v1/items").param("kind", "FINISHED_GOOD").param("q", "lf" + tag.toLowerCase()).header("Authorization", viewer.bearer()))
           .andExpect(status().isOk()).andExpect(jsonPath("$[*].id", hasItem(fg.toString()))).andExpect(jsonPath("$[*].kind", not(hasItem("RAW_MATERIAL"))));
        mvc.perform(get("/api/v1/items").param("q", "item lf" + tag + "1").header("Authorization", viewer.bearer()))
           .andExpect(status().isOk()).andExpect(jsonPath("$[*].code", hasItem("LF" + tag + "1")));
    }

    @Test void updateChangesAllowedFieldsButNeverCodeKindOrBaseUom() throws Exception {
        UUID id = createOk("UP" + tag, "RAW_MATERIAL");
        mvc.perform(put("/api/v1/items/" + id).header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(updateJson("Renamed", true, versionOf(id))))
           .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Renamed")).andExpect(jsonPath("$.isLotTracked").value(true))
           .andExpect(jsonPath("$.code").value("UP" + tag)).andExpect(jsonPath("$.kind").value("RAW_MATERIAL")).andExpect(jsonPath("$.baseUom").value("KG"));
    }

    @Test void updateWithoutPoliciesOrAttributesKeepsThemAndAnEmptyMapClearsThem() throws Exception {
        String body = json("PO" + tag, "Policy item", "RAW_MATERIAL", "KG", true, false, null, null)
                .replace("}", ",\"lotPolicy\":{\"expiryRequired\":true},\"serialPolicy\":{\"prefix\":\"SN\"},\"attributes\":{\"colour\":\"red\"}}");
        UUID id = create(body).id();
        mvc.perform(put("/api/v1/items/" + id).header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(updateJson("Renamed only", true, versionOf(id))))
           .andExpect(status().isOk()).andExpect(jsonPath("$.lotPolicy.expiryRequired").value(true))
           .andExpect(jsonPath("$.serialPolicy.prefix").value("SN")).andExpect(jsonPath("$.attributes.colour").value("red"));
        String clearing = updateJson("Cleared", true, versionOf(id)).replace("\"code\"", "\"lotPolicy\":{},\"serialPolicy\":{},\"attributes\":{},\"code\"");
        mvc.perform(put("/api/v1/items/" + id).header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(clearing))
           .andExpect(status().isOk()).andExpect(jsonPath("$.lotPolicy").doesNotExist()).andExpect(jsonPath("$.serialPolicy").doesNotExist())
           .andExpect(jsonPath("$.attributes.colour").doesNotExist());
    }

    @Test void staleVersionIs409AndLeavesTheItemUnchanged() throws Exception {
        UUID id = createOk("VR" + tag, "RAW_MATERIAL");
        long v = versionOf(id);
        mvc.perform(put("/api/v1/items/" + id).header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(updateJson("First", false, v))).andExpect(status().isOk());
        mvc.perform(put("/api/v1/items/" + id).header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(updateJson("Stale", false, v))).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select name from item.item where id = ?", String.class, id)).isEqualTo("First");
    }

    @Test void deactivateAndActivateToggleStatusWithAudit() throws Exception {
        UUID id = createOk("DA" + tag, "RAW_MATERIAL");
        mvc.perform(post("/api/v1/items/" + id + "/deactivate").header("Authorization", admin.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("INACTIVE"));
        mvc.perform(post("/api/v1/items/" + id + "/activate").header("Authorization", admin.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
        assertThat(jdbc.queryForObject("select count(*) from audit.audit_log where entity_id = ? and action in ('ITEM_DEACTIVATED','ITEM_ACTIVATED')", Integer.class, id)).isEqualTo(2);
    }

    @Test void factoryScopedManagerAndViewerCannotWriteButCanRead() throws Exception {
        UUID id = createOk("RW" + tag, "RAW_MATERIAL");
        mvc.perform(post("/api/v1/items").header("Authorization", factoryAdmin.bearer()).contentType(MediaType.APPLICATION_JSON).content(json("N" + tag, "X", "RAW_MATERIAL", "KG", false, false, null, null)))
           .andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/items/" + id).header("Authorization", factoryAdmin.bearer()).contentType(MediaType.APPLICATION_JSON).content(updateJson("Nope", false, versionOf(id))))
           .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/items/" + id + "/deactivate").header("Authorization", viewer.bearer())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/items/" + id).header("Authorization", viewer.bearer())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/items/" + UUID.randomUUID()).header("Authorization", viewer.bearer())).andExpect(status().isNotFound());
    }
}
