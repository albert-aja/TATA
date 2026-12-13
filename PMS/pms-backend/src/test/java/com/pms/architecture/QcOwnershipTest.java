package com.pms.architecture;

import org.junit.jupiter.api.Test;

class QcOwnershipTest {

    /** Only the qc module may read or write qc.* tables. */
    @Test
    void onlyTheQcModuleMentionsQcTables() throws java.io.IOException {
        java.nio.file.Path root = java.nio.file.Path.of("src/main/java/com/pms");
        java.util.regex.Pattern tables = java.util.regex.Pattern.compile(
                "\\bqc\\.(defect_code|inspection_plan|checklist_item|inspection|inspection_result|defect|attachment|ncr|rework_request|recall|recall_subject|recall_finding|recall_log)\\b");
        try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.walk(root)) {
            java.util.List<String> offenders = files.filter(f -> f.toString().endsWith(".java"))
                    .filter(f -> !f.toString().replace('\\', '/').contains("/com/pms/qc/"))
                    .filter(f -> {
                        try {
                            return tables.matcher(java.nio.file.Files.readString(f)).find();
                        } catch (java.io.IOException e) {
                            throw new RuntimeException(e);
                        }
                    })
                    .map(java.nio.file.Path::toString).toList();
            org.assertj.core.api.Assertions.assertThat(offenders)
                    .as("files outside qc that touch qc.* tables").isEmpty();
        }
    }
}
