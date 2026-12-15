package at.fhtw.swen3.paperless_rest.document.messaging;

import at.fhtw.swen3.paperless_rest.document.persistence.repository.DocumentRepository;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProcessingStatusConsumerTest {
    private final DocumentRepository repository = mock(DocumentRepository.class);
    private final ProcessingStatusConsumer consumer = new ProcessingStatusConsumer(repository);
    private final UUID id = UUID.randomUUID();

    private Message message(String status) {
        var properties = new MessageProperties();
        properties.setContentType("text/plain");
        properties.setHeader("documentId", id.toString());
        properties.setHeader("schemaVersion", "1");
        return new Message(status.getBytes(StandardCharsets.UTF_8), properties);
    }

    @Test void storesWhitelistedStatusAndIgnoresDuplicateOrLateEvent() {
        when(repository.storeProcessingStatus(id, "SUMMARIZING")).thenReturn(1, 0);
        when(repository.existsById(id)).thenReturn(true);
        consumer.process(message("SUMMARIZING"));
        consumer.process(message("SUMMARIZING"));
        verify(repository, times(2)).storeProcessingStatus(id, "SUMMARIZING");
    }

    @Test void rejectsInvalidMessagesWithoutDatabaseAccess() {
        var wrongId = message("OCR_PROCESSING");
        wrongId.getMessageProperties().setHeader("documentId", "invalid");
        var wrongType = message("OCR_PROCESSING");
        wrongType.getMessageProperties().setContentType("application/json");
        var wrongSchema = message("OCR_PROCESSING");
        wrongSchema.getMessageProperties().setHeader("schemaVersion", "2");
        var invalidUtf8 = new Message(new byte[]{(byte) 0xC3, 0x28}, message("OCR_PROCESSING").getMessageProperties());
        for (var m : java.util.List.of(wrongId, wrongType, wrongSchema, invalidUtf8, message("COMPLETED"), message("arbitrary error text"))) {
            assertThatThrownBy(() -> consumer.process(m)).isInstanceOf(AmqpRejectAndDontRequeueException.class);
        }
        verifyNoInteractions(repository);
    }

    @Test void missingDocumentAndDatabaseFailuresPropagateForRetry() {
        assertThatThrownBy(() -> consumer.process(message("OCR_FAILED"))).isInstanceOf(IllegalStateException.class);
        when(repository.storeProcessingStatus(id, "OCR_FAILED"))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("offline"));
        assertThatThrownBy(() -> consumer.process(message("OCR_FAILED")))
                .isInstanceOf(org.springframework.dao.DataAccessResourceFailureException.class);
    }
}
