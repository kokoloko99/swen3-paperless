package at.fhtw.swen3.paperless_batch_worker;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {"batch.cron=-", "batch.pattern=partner-*.xml"})
@Testcontainers
class AccessLogBatchIntegrationTest {
    @Container static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");
    @TempDir static Path inbox;
    @Autowired AccessLogBatch batch;
    @Autowired JdbcTemplate jdbc;
    private static final Path SAMPLES = Path.of("../examples/access-logs");

    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("batch.input", () -> inbox.toString());
    }

    @BeforeEach void reset() throws Exception {
        jdbc.execute("TRUNCATE batch.access_log");
        try (var files = Files.newDirectoryStream(inbox)) {
            for (Path file : files) Files.delete(file);
        }
    }

    @Test void importsBothSamplesAndDeletesOnlyMatchingFiles() throws Exception {
        try (var samples = Files.newDirectoryStream(SAMPLES, "*.xml")) {
            for (Path file : samples) Files.copy(file, inbox.resolve("partner-" + file.getFileName()));
        }
        Path ignored = Files.copy(SAMPLES.resolve("access-portal-2026-12-17.xml"), inbox.resolve("other.xml"));
        batch.processInbox();
        try (var files = Files.list(inbox)) {
            assertThat(files).containsExactly(ignored);
        }
        assertThat(jdbc.queryForList("""
                SELECT source_system || ' ' || action FROM batch.access_log ORDER BY source_system, accessed_at
                """, String.class)).containsExactly("customer-portal VIEW", "customer-portal DOWNLOAD",
                "customer-portal VIEW", "external-archive VIEW", "external-archive DOWNLOAD");
    }

    @Test void invalidSecondActionRollsBackFileAndOtherFilesStillImport() throws Exception {
        String sample = Files.readString(SAMPLES.resolve("access-portal-2026-12-17.xml"));
        Path bad = Files.writeString(inbox.resolve("partner-bad.xml"), sample.replace("DOWNLOAD", "INVALID"));
        Path good = Files.copy(SAMPLES.resolve("access-archive-2026-12-17.xml"), inbox.resolve("partner-good.xml"));
        batch.processInbox();
        assertThat(bad).exists();
        assertThat(good).doesNotExist();
        assertThat(jdbc.queryForList("SELECT source_system FROM batch.access_log", String.class))
                .containsExactly("external-archive", "external-archive");
    }

    @Test void rejectsEmptyLogsAndDoctypes() throws Exception {
        String empty = "<accessLogs sourceSystem='portal'/>";
        Path first = Files.writeString(inbox.resolve("partner-empty.xml"), empty);
        String valid = Files.readString(SAMPLES.resolve("access-portal-2026-12-17.xml"));
        Path second = Files.writeString(inbox.resolve("partner-dtd.xml"),
                "<!DOCTYPE accessLogs>" + valid.substring(valid.indexOf("<accessLogs")));
        batch.processInbox();
        assertThat(first).exists();
        assertThat(second).exists();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM batch.access_log", Integer.class)).isZero();
    }
}
