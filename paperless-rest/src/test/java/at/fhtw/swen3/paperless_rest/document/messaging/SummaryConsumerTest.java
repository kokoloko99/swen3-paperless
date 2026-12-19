package at.fhtw.swen3.paperless_rest.document.messaging;

import at.fhtw.swen3.paperless_rest.document.persistence.repository.DocumentRepository;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class SummaryConsumerTest {
    private final DocumentRepository repository = mock(DocumentRepository.class);
    private final SummaryConsumer consumer = new SummaryConsumer(repository);
    private final UUID id = UUID.randomUUID();

    @Test void storesFailureNotificationWithoutStoringAnEmptySummary() {
        var failure = message("");
        failure.getMessageProperties().setHeader("processingFailed", true);
        when(repository.markProcessingFailed(id)).thenReturn(1);
        consumer.process(failure);
        verify(repository).markProcessingFailed(id);
        verifyNoMoreInteractions(repository);
    }

    @Test void rejectsFailureMessagesContainingDocumentText() {
        var failure = message("unexpected content");
        failure.getMessageProperties().setHeader("processingFailed", true);
        assertThatThrownBy(() -> consumer.process(failure)).isInstanceOf(AmqpRejectAndDontRequeueException.class);
        verifyNoInteractions(repository);
    }

    private Message message(String text) {
        var properties = new MessageProperties();
        properties.setContentType("text/plain");
        properties.setHeader("documentId", id.toString());
        properties.setHeader("schemaVersion", "1");
        return new Message(text.getBytes(StandardCharsets.UTF_8), properties);
    }

    @Test void storesSummaryForItsDocumentAndAcceptsDuplicate() {
        when(repository.storeSummaryIfAbsent(id, "Zusammenfassung €")).thenReturn(1, 0);
        when(repository.existsById(id)).thenReturn(true);
        consumer.process(message("Zusammenfassung €"));
        consumer.process(message("Zusammenfassung €"));
        verify(repository, times(2)).storeSummaryIfAbsent(id, "Zusammenfassung €");
    }

    @Test void retriesMissingDocumentWithoutRecreatingIt() {
        assertThatThrownBy(() -> consumer.process(message("summary")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("not available");
        verify(repository).storeSummaryIfAbsent(id, "summary");
        verify(repository).existsById(id);
        verifyNoMoreInteractions(repository);
    }

    @Test void databaseFailurePropagatesForRetry() {
        when(repository.storeSummaryIfAbsent(any(), anyString()))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("offline"));
        assertThatThrownBy(() -> consumer.process(message("summary")))
                .isInstanceOf(org.springframework.dao.DataAccessResourceFailureException.class);
    }

    @Test void rejectsInvalidMetadataAndSummaryWithoutAccessingDatabase() {
        var invalidId = message("summary");
        invalidId.getMessageProperties().setHeader("documentId", "invalid");
        var wrongSchema = message("summary");
        wrongSchema.getMessageProperties().setHeader("schemaVersion", "2");
        var wrongType = message("summary");
        wrongType.getMessageProperties().setContentType("application/json");
        var invalidUtf8 = new Message(new byte[]{(byte) 0xC3, 0x28}, message("summary").getMessageProperties());
        for (var m : java.util.List.of(invalidId, wrongSchema, wrongType, invalidUtf8, message(" "), message("x".repeat(12001)))) {
            assertThatThrownBy(() -> consumer.process(m)).isInstanceOf(AmqpRejectAndDontRequeueException.class);
        }
        verifyNoInteractions(repository);
    }

    @Test void declaresSummaryQueueWithDurableDeadLetterQueue() {
        var queues = new RabbitMqConfiguration().summaryQueues("summary").getDeclarablesByType(Queue.class);
        assertThat(queues).hasSize(2).allMatch(Queue::isDurable);
        assertThat(queues.getFirst().getArguments()).containsEntry("x-dead-letter-routing-key", "summary.dead");
    }
}
