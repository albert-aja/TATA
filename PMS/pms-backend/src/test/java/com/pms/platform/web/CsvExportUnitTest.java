package com.pms.platform.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

class CsvExportUnitTest {

    @Test
    void escapesCommasQuotesAndNeutralizesSpreadsheetFormulasWhilePreservingNegativeNumbers() {
        String csv = CsvExport.toCsv(
                List.of("Code", "Note", "Variance"),
                List.of(
                        List.of("=SUM(A1:A2)", "Contains, comma and \"quotes\"", new BigDecimal("-12.50")),
                        List.of("+cmd", "@calc", 42),
                        List.of("-textFormula", "ok", true)));

        assertThat(csv).contains("'=SUM(A1:A2),\"Contains, comma and \"\"quotes\"\"\",-12.50\r\n");
        assertThat(csv).contains("'+cmd,'@calc,42\r\n");
        assertThat(csv).contains("'-textFormula,ok,true\r\n");
    }

    @Test
    void setsCsvAttachmentHeadersSafely() {
        ResponseEntity<byte[]> resp = CsvExport.response("bad/name;csv", List.of("A"), List.of(List.of("1")));
        assertThat(resp.getHeaders().getContentType().toString()).contains("text/csv");
        assertThat(resp.getHeaders().getContentDisposition().getFilename()).isEqualTo("bad_name_csv.csv");
        assertThat(resp.getHeaders().getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(new String(resp.getBody(), StandardCharsets.UTF_8)).isEqualTo("A\r\n1\r\n");
    }
}
