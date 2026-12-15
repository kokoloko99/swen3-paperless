package at.fhtw.swen3.paperless_genai_worker;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class GenaiWorkerTest {
    private final SummaryGenerator generator = mock(SummaryGenerator.class);
    private final SummaryPublisher publisher = mock(SummaryPublisher.class);
    private final ProcessingStatusPublisher statuses = mock(ProcessingStatusPublisher.class);
    private final GenaiWorker worker = new GenaiWorker(generator, publisher, statuses);
    private final String id = UUID.randomUUID().toString();

    private Message message() {
        var p = new MessageProperties();
        p.setContentType("text/plain");
        p.setHeader("documentId", id);
        p.setHeader("schemaVersion", "1");
        return new Message("OCR Text".getBytes(StandardCharsets.UTF_8), p);
    }

    @Test void publishesSummaryOnlyAfterSuccessfulGeneration() {
        when(generator.summarize("OCR Text")).thenReturn("Summary");
        worker.process(message());
        var order = inOrder(statuses, generator, publisher);
        order.verify(statuses).publish(id, "SUMMARIZING");
        order.verify(generator).summarize("OCR Text");
        order.verify(publisher).publish(id, "Summary");
    }

    @Test void apiFailureDoesNotPublishAndPropagatesForRetry() {
        when(generator.summarize(anyString())).thenThrow(new ProcessingException("unavailable"));
        assertThatThrownBy(() -> worker.process(message())).isInstanceOf(ProcessingException.class);
        verifyNoInteractions(publisher);
    }

    @Test void brokerFailureDoesNotAcknowledgeOcrResult() {
        when(generator.summarize(anyString())).thenReturn("Summary");
        doThrow(new ProcessingException("broker unavailable")).when(publisher).publish(id, "Summary");
        assertThatThrownBy(() -> worker.process(message())).isInstanceOf(ProcessingException.class);
    }

    @Test void rejectsMalformedMessagesWithoutCallingApi() {
        var invalidId = message();
        invalidId.getMessageProperties().setHeader("documentId", "invalid");
        var invalidSchema = message();
        invalidSchema.getMessageProperties().setHeader("schemaVersion", "2");
        var invalidType = message();
        invalidType.getMessageProperties().setContentType("application/json");
        var invalidUtf8 = new Message(new byte[]{(byte) 0xC3, 0x28}, message().getMessageProperties());
        for (var m : java.util.List.of(invalidId, invalidSchema, invalidType, invalidUtf8)) {
            assertThatThrownBy(() -> worker.process(m)).isInstanceOf(AmqpRejectAndDontRequeueException.class);
        }
        verifyNoInteractions(generator, publisher);
    }
}
