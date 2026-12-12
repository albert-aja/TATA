package com.pms.architecture;

import org.junit.jupiter.api.Test;

class NotificationOwnershipTest {

    /** Only the notification module may read or write notif.* tables (it owns that data). */
    @Test
    void onlyTheNotificationModuleMentionsNotifTables() throws java.io.IOException {
        java.nio.file.Path root = java.nio.file.Path.of("src/main/java/com/pms");
        java.util.regex.Pattern tables = java.util.regex.Pattern.compile("\\bnotif\\.notification\\b");
        try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.walk(root)) {
            java.util.List<String> offenders = files.filter(f -> f.toString().endsWith(".java"))
                    .filter(f -> !f.toString().replace('\\', '/').contains("/com/pms/notification/"))
                    .filter(f -> {
                        try {
                            return tables.matcher(java.nio.file.Files.readString(f)).find();
                        } catch (java.io.IOException e) {
                            throw new RuntimeException(e);
                        }
                    })
                    .map(java.nio.file.Path::toString).toList();
            org.assertj.core.api.Assertions.assertThat(offenders).as("files outside notification that touch notif.* tables").isEmpty();
        }
    }
}
