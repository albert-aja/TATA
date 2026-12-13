package com.pms.qc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pms.inventory.InventoryClass;
import com.pms.inventory.InventoryPostingService;
import com.pms.inventory.LotSpec;
import com.pms.inventory.MovementKind;
import com.pms.inventory.PostingCommand;
import com.pms.support.PostgresIT;
import com.pms.support.TestDecoderConfig;
import com.pms.support.TestUsers;
import com.pms.support.TestUsers.User;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class NcrReworkApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired InventoryPostingService posting;
    @Autowired TransactionTemplate tx;

    private static final ObjectMapper JSON = new ObjectMapper();

    UUID fa, fb, whA, binA, itemId, lotUseAsIs, lotRework, lotScrap;
    User mgrA, mgrA2, mgrB, viewerA;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "ONCR" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LNCR" + tag);
        fa = UUID.randomUUID();
        fb = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FA')", fa, org, le, "FNA" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FB')", fb, org, le, "FNB" + tag);
        whA = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'W1', 'W1')", whA, fa);
        binA = UUID.randomUUID();
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'B1')", binA, whA);

        itemId = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, is_lot_tracked) values (?, ?, 'Bearing', 'RAW_MATERIAL', 'PCS', true)",
                itemId, "NCR-" + tag);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), itemId, fa);

        lotUseAsIs = quarantinedLot("LOT-UAI-" + tag);
        lotRework = quarantinedLot("LOT-RWK-" + tag);
        lotScrap = quarantinedLot("LOT-SCR-" + tag);

        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        mgrA2 = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        mgrB = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fb);
        viewerA = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);
    }

    private UUID quarantinedLot(String lotNo) {
        return tx.execute(s -> posting.post(new PostingCommand(
                fa, whA, binA, itemId, InventoryClass.RAW, MovementKind.RECEIPT,
                BigDecimal.TEN, "PCS", new LotSpec(lotNo, null, null, null, "QUARANTINE"),
                null, "TEST_RECEIPT", UUID.randomUUID(), "1", UUID.randomUUID(), null)).lotId());
    }

    @Test
    void ncrFourEyesReworkAndLotDispositionsPlusCrossFactory404() throws Exception {
        // 1. Create NCR with USE_AS_IS -> submit -> self-approve rejected -> peer approve releases lot to AVAILABLE
        MvcResult uaiRes = mvc.perform(post("/api/v1/qc/ncrs")
                        .header("Authorization", mgrA.bearer())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "factoryId": "%s",
                                  "itemId": "%s",
                                  "lotId": "%s",
                                  "qty": 5,
                                  "title": "Minor cosmetic mark",
                                  "disposition": "USE_AS_IS"
                                }""".formatted(fa, itemId, lotUseAsIs)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andReturn();
        String uaiId = JSON.readTree(uaiRes.getResponse().getContentAsString()).get("id").asText();

        MockMultipartFile file = new MockMultipartFile("file", "ncr-photo.jpg", "image/jpeg", "jpg".getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/api/v1/qc/ncrs/{id}/attachments", uaiId)
                        .file(file)
                        .header("Authorization", mgrA.bearer()))
                .andExpect(status().isCreated());

        mvc.perform(post("/api/v1/qc/ncrs/{id}/submit", uaiId).header("Authorization", mgrA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"));

        // Approval notification sent to mgrA2
        mvc.perform(get("/api/v1/notifications").header("Authorization", mgrA2.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].type", hasItem("APPROVAL_WAITING")));

        // Self-approval blocked
        mvc.perform(post("/api/v1/qc/ncrs/{id}/approve", uaiId).header("Authorization", mgrA.bearer()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("FOUR_EYES_VIOLATION"));

        // Cross-factory access returns 404
        mvc.perform(get("/api/v1/qc/ncrs/{id}", uaiId).header("Authorization", mgrB.bearer()))
                .andExpect(status().isNotFound());

        // Peer approves USE_AS_IS -> lot becomes AVAILABLE
        mvc.perform(post("/api/v1/qc/ncrs/{id}/approve", uaiId)
                        .header("Authorization", mgrA2.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Within tolerance\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.lotStatus").value("AVAILABLE"));

        // 2. REWORK NCR -> auto-creates rework request -> cannot close until rework completed
        MvcResult rwkNcrRes = mvc.perform(post("/api/v1/qc/ncrs")
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "factoryId": "%s",
                                  "itemId": "%s",
                                  "lotId": "%s",
                                  "qty": 4,
                                  "title": "Deburr edge",
                                  "disposition": "REWORK"
                                }""".formatted(fa, itemId, lotRework)))
                .andExpect(status().isCreated())
                .andReturn();
        String rwkNcrId = JSON.readTree(rwkNcrRes.getResponse().getContentAsString()).get("id").asText();

        mvc.perform(post("/api/v1/qc/ncrs/{id}/submit", rwkNcrId).header("Authorization", mgrA.bearer()))
                .andExpect(status().isOk());

        MvcResult rwkAppRes = mvc.perform(post("/api/v1/qc/ncrs/{id}/approve", rwkNcrId).header("Authorization", mgrA2.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reworks", hasSize(1)))
                .andReturn();
        String reworkId = JSON.readTree(rwkAppRes.getResponse().getContentAsString()).get("reworks").get(0).get("id").asText();

        // Closing NCR while rework is OPEN fails
        mvc.perform(post("/api/v1/qc/ncrs/{id}/close", rwkNcrId).header("Authorization", mgrA.bearer()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("REWORK_INCOMPLETE"));

        mvc.perform(post("/api/v1/qc/reworks/{id}/start", reworkId).header("Authorization", mgrA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        mvc.perform(post("/api/v1/qc/reworks/{id}/complete", reworkId)
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"completionNote\":\"Deburred\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        mvc.perform(post("/api/v1/qc/ncrs/{id}/close", rwkNcrId).header("Authorization", mgrA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));

        // 3. SCRAP NCR -> lot transitions to REJECTED
        MvcResult scrapRes = mvc.perform(post("/api/v1/qc/ncrs")
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "factoryId": "%s",
                                  "itemId": "%s",
                                  "lotId": "%s",
                                  "qty": 2,
                                  "title": "Cracked",
                                  "disposition": "SCRAP"
                                }""".formatted(fa, itemId, lotScrap)))
                .andExpect(status().isCreated())
                .andReturn();
        String scrapId = JSON.readTree(scrapRes.getResponse().getContentAsString()).get("id").asText();
        mvc.perform(post("/api/v1/qc/ncrs/{id}/submit", scrapId).header("Authorization", mgrA.bearer()))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/qc/ncrs/{id}/approve", scrapId).header("Authorization", mgrA2.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lotStatus").value("REJECTED"));

        assertThat(jdbc.queryForObject("select status from inv.lot where id = ?", String.class, lotScrap)).isEqualTo("REJECTED");

        mvc.perform(get("/api/v1/qc/ncrs").header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Total-Count"))
                .andExpect(jsonPath("$", hasSize(3)));

        // viewerA cannot submit or approve
        mvc.perform(put("/api/v1/qc/ncrs/{id}", uaiId)
                        .header("Authorization", viewerA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"qty\":1,\"title\":\"X\",\"disposition\":\"SCRAP\"}"))
                .andExpect(status().isForbidden());
    }
}
