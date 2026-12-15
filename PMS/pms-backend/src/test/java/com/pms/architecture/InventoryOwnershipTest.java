package com.pms.architecture;

import org.junit.jupiter.api.Test;

class InventoryOwnershipTest {

    /** Only the inventory module may write or read inv.* tables (it owns that data). */
    @Test
    void onlyTheInventoryModuleMentionsInventoryTables() throws java.io.IOException {
        java.nio.file.Path root = java.nio.file.Path.of("src/main/java/com/pms");
        java.util.regex.Pattern tables = java.util.regex.Pattern.compile("\\binv\\.(stock_ledger|stock_balance|lot|serial_unit|adjustment|pallet|pallet_content|pallet_movement|putaway_task|label_print_log|reservation|replenishment_signal|ship_to_party|shipment|shipment_pallet|shipment_line|shipment_line_serial|transfer|transfer_line|stock_count|stock_count_line)");
        try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.walk(root)) {
            java.util.List<String> offenders = files.filter(f -> f.toString().endsWith(".java"))
                    .filter(f -> !f.toString().replace('\\', '/').contains("/com/pms/inventory/"))
                    .filter(f -> { try { return tables.matcher(java.nio.file.Files.readString(f)).find(); } catch (java.io.IOException e) { throw new RuntimeException(e); } })
                    .map(java.nio.file.Path::toString).toList();
            org.assertj.core.api.Assertions.assertThat(offenders).as("files outside inventory that touch inv.* tables").isEmpty();
        }
    }
}
