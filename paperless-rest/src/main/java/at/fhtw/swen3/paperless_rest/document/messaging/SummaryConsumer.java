package at.fhtw.swen3.paperless_rest.document.messaging;

import at.fhtw.swen3.paperless_rest.document.persistence.repository.DocumentRepository;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class SummaryConsumer {
    private static final Logger log = LoggerFactory.getLogger(SummaryConsumer.class);
    private final DocumentRepository repository;

    public SummaryConsumer(DocumentRepository repository) { this.repository = repository; }

    @Transactional
    @RabbitListener(queues = "${paperless.summary.queue}")
    public void process(Message message) {
        UUID id;
        String summary;
        boolean failed;
        try {
            var p = message.getMessageProperties();
            String rawId = (String) p.getHeaders().get("documentId");
            id = UUID.fromString(rawId);
            summary = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(message.getBody())).toString();
            failed = Boolean.TRUE.equals(p.getHeaders().get("processingFailed"));
            if (!id.toString().equals(rawId) || !"1".equals(p.getHeaders().get("schemaVersion"))
                    || !"text/plain".equals(p.getContentType())
                    || (failed ? !summary.isEmpty() : summary.isBlank() || summary.length() > 12000)) {
                throw new IllegalArgumentException("Invalid summary metadata or text");
            }
        } catch (RuntimeException | CharacterCodingException ex) {
            log.warn("Rejected invalid summary message");
            throw new AmqpRejectAndDontRequeueException("Invalid summary message", ex);
        }
        try {
            int updated = failed ? repository.markProcessingFailed(id) : repository.storeSummaryIfAbsent(id, summary);
            if (updated == 0 && !repository.existsById(id)) {
                // Upload may still be committing. Retry boundedly; never recreate a deleted document.
                throw new IllegalStateException("Summary target document is not available");
            }
            log.info("Processing result for document {}: failed={}, affected {} rows", id, failed, updated);
        } catch (RuntimeException ex) {
            log.error("Summary persistence failed for document {} ({})", id, ex.getClass().getSimpleName());
            throw ex;
        }
    }
}
