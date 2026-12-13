package com.pms.architecture;

import org.junit.jupiter.api.Test;

class CostOwnershipTest {

    /** Only the cost module may read or write cost.* tables. */
    @Test
    void onlyTheCostModuleMentionsCostTables() throws java.io.IOException {
        java.nio.file.Path root = java.nio.file.Path.of("src/main/java/com/pms");
        java.util.regex.Pattern tables = java.util.regex.Pattern.compile(
                "\\bcost\\.(lifecycle_history|cost_rate|overhead_pool|overhead_allocation_rule|standard_cost_series|standard_cost_revision|standard_cost_element|cost_ledger|production_cost|production_cost_element|production_cost_unit|production_cost_completeness|cost_adjustment|production_variance)\\b");
        try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.walk(root)) {
            java.util.List<String> offenders = files.filter(f -> f.toString().endsWith(".java"))
                    .filter(f -> !f.toString().replace('\\', '/').contains("/com/pms/cost/"))
                    .filter(f -> {
                        try {
                            return tables.matcher(java.nio.file.Files.readString(f)).find();
                        } catch (java.io.IOException e) {
                            throw new RuntimeException(e);
                        }
                    })
                    .map(java.nio.file.Path::toString).toList();
            org.assertj.core.api.Assertions.assertThat(offenders)
                    .as("files outside cost that touch cost.* tables").isEmpty();
        }
    }
}
