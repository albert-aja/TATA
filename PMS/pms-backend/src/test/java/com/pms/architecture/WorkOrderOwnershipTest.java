package com.pms.architecture;

import org.junit.jupiter.api.Test;

class WorkOrderOwnershipTest {

    /** Only the work order module may read or write wo.* tables (it owns that data). */
    @Test
    void onlyTheWoModuleMentionsWoTables() throws java.io.IOException {
        java.nio.file.Path root = java.nio.file.Path.of("src/main/java/com/pms");
        java.util.regex.Pattern tables = java.util.regex.Pattern.compile("\\bwo\\.(work_order|wo_operation|wo_material_requirement|wo_status_history|wo_command|wo_movement|wo_defect|serial_counter|downtime_category|downtime_event|production_plan|plan_line)\\b");
        try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.walk(root)) {
            java.util.List<String> offenders = files.filter(f -> f.toString().endsWith(".java"))
                    .filter(f -> !f.toString().replace('\\', '/').contains("/com/pms/wo/"))
                    .filter(f -> { try { return tables.matcher(java.nio.file.Files.readString(f)).find(); } catch (java.io.IOException e) { throw new RuntimeException(e); } })
                    .map(java.nio.file.Path::toString).toList();
            org.assertj.core.api.Assertions.assertThat(offenders).as("files outside wo that touch wo.* tables").isEmpty();
        }
    }
}
