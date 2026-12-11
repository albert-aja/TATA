package com.pms.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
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
class CategoryApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    User admin, factoryAdmin;
    String tag;

    @BeforeEach
    void fixture() {
        tag = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID(), factory = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "O" + tag + "A");
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LE" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", factory, org, le, "F" + tag);
        admin = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        factoryAdmin = TestUsers.create(jdbc, "SUPER_ADMIN", "FACTORY", factory);
    }

    private String body(String code, String name, UUID parent) {
        return "{\"code\":\"" + code + "\",\"name\":\"" + name + "\"" + (parent == null ? "" : ",\"parentId\":\"" + parent + "\"") + "}";
    }

    private UUID create(String code, UUID parent) throws Exception {
        MvcResult r = mvc.perform(post("/api/v1/item-categories").header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(body(code, "Cat " + code, parent)))
                .andExpect(status().isCreated()).andReturn();
        return UUID.fromString(r.getResponse().getContentAsString().replaceAll(".*\"id\":\"([0-9a-f-]{36})\".*", "$1"));
    }

    private long versionOf(UUID id) { return jdbc.queryForObject("select version from item.category where id = ?", Long.class, id); }

    private String update(String name, UUID parent, boolean active, long version) {
        return "{\"name\":\"" + name + "\",\"parentId\":" + (parent == null ? "null" : "\"" + parent + "\"") + ",\"active\":" + active + ",\"version\":" + version + "}";
    }

    @Test void createsRootAndChildAndListsThemInOrder() throws Exception {
        UUID root = create("R" + tag, null);
        UUID child = create("C" + tag, root);
        mvc.perform(get("/api/v1/item-categories").header("Authorization", factoryAdmin.bearer()))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$[*].id", hasItem(root.toString())))
           .andExpect(jsonPath("$[?(@.id=='" + child + "')].parentId", hasItem(root.toString())));
    }

    @Test void duplicateCodeDifferingOnlyByCaseIs409() throws Exception {
        create("D" + tag, null);
        mvc.perform(post("/api/v1/item-categories").header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(body(("d" + tag).toLowerCase(), "Dup", null)))
           .andExpect(status().isConflict());
    }

    @Test void unknownParentIs404() throws Exception {
        mvc.perform(post("/api/v1/item-categories").header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(body("U" + tag, "X", UUID.randomUUID())))
           .andExpect(status().isNotFound());
    }

    @Test void aCategoryCannotBecomeItsOwnDescendantsChild() throws Exception {
        UUID a = create("A" + tag, null), b = create("B" + tag, a), c = create("E" + tag, b);
        mvc.perform(put("/api/v1/item-categories/" + a).header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(update("Cat A", c, true, versionOf(a))))
           .andExpect(status().isUnprocessableEntity());
        mvc.perform(put("/api/v1/item-categories/" + a).header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(update("Cat A", a, true, versionOf(a))))
           .andExpect(status().isUnprocessableEntity());
    }

    @Test void cannotDeactivateAParentWithAnActiveChild() throws Exception {
        UUID parent = create("P" + tag, null);
        create("K" + tag, parent);
        mvc.perform(put("/api/v1/item-categories/" + parent).header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(update("Cat P", null, false, versionOf(parent))))
           .andExpect(status().isUnprocessableEntity());
    }

    @Test void staleVersionIs409AndChangesNothing() throws Exception {
        UUID id = create("V" + tag, null);
        long v = versionOf(id);
        mvc.perform(put("/api/v1/item-categories/" + id).header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(update("First", null, true, v)))
           .andExpect(status().isOk());
        mvc.perform(put("/api/v1/item-categories/" + id).header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(update("Stale", null, true, v)))
           .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select name from item.category where id = ?", String.class, id)).isEqualTo("First");
    }

    @Test void factoryScopedManagerCannotWriteButCanRead() throws Exception {
        mvc.perform(post("/api/v1/item-categories").header("Authorization", factoryAdmin.bearer()).contentType(MediaType.APPLICATION_JSON).content(body("F" + tag, "X", null)))
           .andExpect(status().isForbidden());
        UUID id = create("W" + tag, null);
        mvc.perform(put("/api/v1/item-categories/" + id).header("Authorization", factoryAdmin.bearer()).contentType(MediaType.APPLICATION_JSON).content(update("Nope", null, true, versionOf(id))))
           .andExpect(status().isForbidden());
    }
}
