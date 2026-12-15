package com.pms.architecture;

import org.junit.jupiter.api.Test;

class ApprovalOwnershipTest {

    /** Only the approval module may read or write approval.* tables (it owns that data). */
    @Test
    void onlyTheApprovalModuleMentionsApprovalTables() throws java.io.IOException {
        java.nio.file.Path root = java.nio.file.Path.of("src/main/java/com/pms");
        java.util.regex.Pattern tables = java.util.regex.Pattern.compile(
                "\\bapproval\\.(policy|policy_step|policy_step_approver|request|request_step|decision|history)\\b");
        try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.walk(root)) {
            java.util.List<String> offenders = files.filter(f -> f.toString().endsWith(".java"))
                    .filter(f -> !f.toString().replace('\\', '/').contains("/com/pms/approval/"))
                    .filter(f -> {
                        try {
                            return tables.matcher(java.nio.file.Files.readString(f)).find();
                        } catch (java.io.IOException e) {
                            throw new RuntimeException(e);
                        }
                    })
                    .map(java.nio.file.Path::toString).toList();
            org.assertj.core.api.Assertions.assertThat(offenders)
                    .as("files outside approval that touch approval.* tables").isEmpty();
        }
    }
}
