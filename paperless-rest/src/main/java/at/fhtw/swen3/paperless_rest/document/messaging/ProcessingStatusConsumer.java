package at.fhtw.swen3.paperless_rest.document.messaging;

import at.fhtw.swen3.paperless_rest.document.persistence.repository.DocumentRepository;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class ProcessingStatusConsumer {
    private static final Set<String> STATUSES = Set.of("OCR_PROCESSING", "SUMMARY_PENDING", "SUMMARIZING", "OCR_FAILED", "SUMMARY_FAILED");
    private final DocumentRepository repository;

    public ProcessingStatusConsumer(DocumentRepository repository) { this.repository = repository; }

    @Transactional
    @RabbitListener(queues = "${paperless.processing.queue}")
    public void process(Message message) {
        UUID id;
        String status;
        try {
            var p = message.getMessageProperties();
            String rawId = (String) p.getHeaders().get("documentId");
            id = UUID.fromString(rawId);
            status = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(message.getBody())).toString();
            if (!id.toString().equals(rawId) || !"text/plain".equals(p.getContentType())
                    || !"1".equals(p.getHeaders().get("schemaVersion")) || !STATUSES.contains(status)) {
                throw new IllegalArgumentException("Invalid processing status");
            }
        } catch (RuntimeException | CharacterCodingException ex) {
            throw new AmqpRejectAndDontRequeueException("Invalid processing status message");
        }
        int updated = repository.storeProcessingStatus(id, status);
        if (updated == 0 && !repository.existsById(id)) {
            throw new IllegalStateException("Processing status target document is not available");
        }
        LoggerFactory.getLogger(getClass()).info("Processing status {} for document {} affected {} rows", status, id, updated);
    }
}
