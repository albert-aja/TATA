package com.pms.architecture;

import org.junit.jupiter.api.Test;

class RoutingOwnershipTest {

    /** Only the routing module may read or write rtg.* tables (it owns that data). */
    @Test
    void onlyTheRoutingModuleMentionsRtgTables() throws java.io.IOException {
        java.nio.file.Path root = java.nio.file.Path.of("src/main/java/com/pms");
        java.util.regex.Pattern tables = java.util.regex.Pattern.compile("\\brtg\\.(routing|routing_version|routing_operation|operation_assignment)\\b");
        try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.walk(root)) {
            java.util.List<String> offenders = files.filter(f -> f.toString().endsWith(".java"))
                    .filter(f -> !f.toString().replace('\\', '/').contains("/com/pms/routing/"))
                    .filter(f -> { try { return tables.matcher(java.nio.file.Files.readString(f)).find(); } catch (java.io.IOException e) { throw new RuntimeException(e); } })
                    .map(java.nio.file.Path::toString).toList();
            org.assertj.core.api.Assertions.assertThat(offenders).as("files outside routing that touch rtg.* tables").isEmpty();
        }
    }
}
