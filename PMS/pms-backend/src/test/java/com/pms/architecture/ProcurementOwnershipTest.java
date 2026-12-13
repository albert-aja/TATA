package com.pms.architecture;

import org.junit.jupiter.api.Test;

class ProcurementOwnershipTest {

    /** Only the procurement module reads or writes proc.* tables. */
    @Test
    void onlyProcurementMentionsProcurementTables() throws java.io.IOException {
        java.nio.file.Path root = java.nio.file.Path.of("src/main/java/com/pms");
        java.util.regex.Pattern tables = java.util.regex.Pattern.compile("\\bproc\\.(supplier|purchase_order|purchase_order_line|goods_receipt|goods_receipt_line|supplier_return|supplier_return_line|supplier_return_serial)");
        try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.walk(root)) {
            java.util.List<String> offenders = files.filter(f -> f.toString().endsWith(".java"))
                    .filter(f -> !f.toString().replace('\\', '/').contains("/com/pms/procurement/"))
                    .filter(f -> { try { return tables.matcher(java.nio.file.Files.readString(f)).find(); } catch (java.io.IOException e) { throw new RuntimeException(e); } })
                    .map(java.nio.file.Path::toString).toList();
            org.assertj.core.api.Assertions.assertThat(offenders).as("files outside procurement that touch proc.* tables").isEmpty();
        }
    }

    /** The reverse: procurement never writes stock tables itself (InventoryOwnershipTest covers inv.*; this pins the intent for the module). */
    @Test
    void procurementNeverMentionsInventoryTables() throws java.io.IOException {
        java.nio.file.Path root = java.nio.file.Path.of("src/main/java/com/pms/procurement");
        try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.walk(root)) {
            java.util.List<String> offenders = files.filter(f -> f.toString().endsWith(".java"))
                    .filter(f -> { try { return java.nio.file.Files.readString(f).matches("(?s).*\\binv\\.[a-z_]+.*"); } catch (java.io.IOException e) { throw new RuntimeException(e); } })
                    .map(java.nio.file.Path::toString).toList();
            org.assertj.core.api.Assertions.assertThat(offenders).isEmpty();
        }
    }
}
