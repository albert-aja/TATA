package com.pms.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class MigrationFilesTest {

    private static final Path DIR = Path.of("src/main/resources/db/migration");

    private List<Path> migrations() throws IOException {
        try (Stream<Path> s = Files.list(DIR)) {
            return s.filter(p -> p.getFileName().toString().endsWith(".sql")).sorted().toList();
        }
    }

    @Test
    void versionsAreContiguousFromOne() throws IOException {
        Pattern p = Pattern.compile("^V(\\d+)__.+\\.sql$");
        List<Integer> versions = migrations().stream().map(f -> {
            Matcher m = p.matcher(f.getFileName().toString());
            assertThat(m.matches()).as("file name %s", f.getFileName()).isTrue();
            return Integer.parseInt(m.group(1));
        }).sorted().toList();
        assertThat(versions).isNotEmpty();
        for (int i = 0; i < versions.size(); i++) {
            assertThat(versions.get(i)).isEqualTo(i + 1);
        }
    }

    @Test
    void migrationsNeverReferenceSmsOrDropTables() throws IOException {
        Pattern forbidden = Pattern.compile("(?i)\\bsms\\b|core-backend|dblink|postgres_fdw|foreign\\s+server|drop\\s+table");
        for (Path f : migrations()) {
            assertThat(forbidden.matcher(Files.readString(f)).find())
                    .as("forbidden reference in %s", f.getFileName()).isFalse();
        }
    }
}
