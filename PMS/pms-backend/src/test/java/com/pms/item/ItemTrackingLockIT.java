package com.pms.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pms.support.PostgresIT;
import com.pms.support.TestDecoderConfig;
import com.pms.support.TestUsers;
import com.pms.support.TestUsers.User;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** Tracking flags are locked once any ItemUsageChecker reports the item as used. */
@AutoConfigureMockMvc
@Import({TestDecoderConfig.class, ItemTrackingLockIT.UsageConfig.class})
class ItemTrackingLockIT extends PostgresIT {

    static final Set<UUID> USED = ConcurrentHashMap.newKeySet();

    @TestConfiguration
    static class UsageConfig {
        @Bean ItemUsageChecker testUsage() { return USED::contains; }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    User admin;
    UUID item;

    @BeforeEach
    void fixture() throws Exception {
        admin = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        String code = "LK" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        MvcResult r = mvc.perform(post("/api/v1/items").header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + code + "\",\"name\":\"Lock item\",\"kind\":\"RAW_MATERIAL\",\"baseUom\":\"KG\",\"isLotTracked\":false,\"isSerialTracked\":false,\"isPurchased\":true,\"isManufactured\":false,\"isSoldExternally\":false}"))
                .andExpect(status().isCreated()).andReturn();
        item = UUID.fromString(r.getResponse().getContentAsString().replaceAll(".*\"id\":\"([0-9a-f-]{36})\".*", "$1"));
    }

    private long version() { return jdbc.queryForObject("select version from item.item where id = ?", Long.class, item); }

    private String body(String name, boolean lot, boolean serial) {
        return "{\"name\":\"" + name + "\",\"isLotTracked\":" + lot + ",\"isSerialTracked\":" + serial + ",\"isPurchased\":true,\"isManufactured\":false,\"isSoldExternally\":false,\"version\":" + version() + "}";
    }

    @Test void flagsAreFreeToChangeBeforeTheItemIsUsed() throws Exception {
        mvc.perform(put("/api/v1/items/" + item).header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(body("Lock item", true, false)))
           .andExpect(status().isOk()).andExpect(jsonPath("$.isLotTracked").value(true));
    }

    @Test void changingTrackingAfterUseIs422AndChangesNothing() throws Exception {
        USED.add(item);
        mvc.perform(put("/api/v1/items/" + item).header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(body("Renamed", true, false)))
           .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("Tracking cannot change")));
        mvc.perform(put("/api/v1/items/" + item).header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(body("Renamed", false, true)))
           .andExpect(status().isUnprocessableEntity());
        assertThat(jdbc.queryForObject("select name from item.item where id = ?", String.class, item)).isEqualTo("Lock item");
    }

    @Test void otherFieldsStayEditableAfterUseWhenTrackingIsUnchanged() throws Exception {
        USED.add(item);
        mvc.perform(put("/api/v1/items/" + item).header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(body("Renamed", false, false)))
           .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Renamed"));
    }
}
