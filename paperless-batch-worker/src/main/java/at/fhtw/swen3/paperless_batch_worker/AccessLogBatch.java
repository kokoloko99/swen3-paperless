package at.fhtw.swen3.paperless_batch_worker;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class AccessLogBatch {
    private static final Logger log = LoggerFactory.getLogger(AccessLogBatch.class);
    private final AccessLogService service;
    private final Path inbox;
    private final String pattern;

    public AccessLogBatch(AccessLogService service, @Value("${batch.input}") Path inbox,
                          @Value("${batch.pattern}") String pattern) {
        this.service = service;
        this.inbox = inbox;
        this.pattern = pattern;
    }

    @Scheduled(cron = "${batch.cron}", zone = "Europe/Vienna")
    public void processInbox() throws IOException {
        Files.createDirectories(inbox);
        try (var files = Files.newDirectoryStream(inbox, pattern)) {
            for (Path file : files) {
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) continue;
                try {
                    service.importFile(file);
                    // The transaction has committed before we remove the input.
                    Files.delete(file);
                    log.info("Imported {}", file.getFileName());
                } catch (Exception ex) {
                    log.warn("Retained {} for retry ({})", file.getFileName(), ex.getClass().getSimpleName());
                }
            }
        }
    }
}
