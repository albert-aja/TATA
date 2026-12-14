package com.pms.platform.web;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** RFC-4180 CSV exporter with spreadsheet formula-injection neutralization. */
public final class CsvExport {

    private static final MediaType TEXT_CSV_UTF8 = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private CsvExport() { }

    public static String toCsv(List<String> headers, List<List<Object>> rows) {
        StringBuilder sb = new StringBuilder();
        appendRow(sb, headers);
        if (rows != null) {
            for (List<Object> row : rows) {
                appendRow(sb, row);
            }
        }
        return sb.toString();
    }

    public static ResponseEntity<byte[]> response(String filename, List<String> headers, List<List<Object>> rows) {
        String safeName = (filename == null || filename.isBlank()) ? "report.csv" : filename.replaceAll("[^a-zA-Z0-9._-]", "_");
        if (!safeName.toLowerCase().endsWith(".csv")) {
            safeName = safeName + ".csv";
        }
        byte[] bytes = toCsv(headers, rows).getBytes(StandardCharsets.UTF_8);
        HttpHeaders httpHeaders = new HttpHeaders();
        httpHeaders.setContentType(TEXT_CSV_UTF8);
        httpHeaders.setContentDisposition(ContentDisposition.attachment().filename(safeName, StandardCharsets.UTF_8).build());
        httpHeaders.add("X-Content-Type-Options", "nosniff");
        return ResponseEntity.ok().headers(httpHeaders).body(bytes);
    }

    private static void appendRow(StringBuilder sb, List<?> cells) {
        if (cells == null || cells.isEmpty()) {
            sb.append("\r\n");
            return;
        }
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(formatCell(cells.get(i)));
        }
        sb.append("\r\n");
    }

    private static String formatCell(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof Number || value instanceof Boolean) {
            return value.toString();
        }
        String raw = Objects.toString(value, "");
        if (!raw.isEmpty()) {
            char first = raw.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
                raw = "'" + raw;
            }
        }
        boolean needsQuotes = raw.indexOf(',') >= 0 || raw.indexOf('"') >= 0
                || raw.indexOf('\n') >= 0 || raw.indexOf('\r') >= 0;
        if (!needsQuotes) {
            return raw;
        }
        return "\"" + raw.replace("\"", "\"\"") + "\"";
    }
}
