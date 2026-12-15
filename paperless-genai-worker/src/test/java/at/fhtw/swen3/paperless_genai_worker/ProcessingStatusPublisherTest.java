package at.fhtw.swen3.paperless_genai_worker;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.*;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.core.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProcessingStatusPublisherTest {
    private final RabbitTemplate template = mock(RabbitTemplate.class);
    private final RabbitOperations operations = mock(RabbitOperations.class);
    private final ProcessingStatusPublisher publisher = new ProcessingStatusPublisher(template, "processing");
    private final String id = UUID.randomUUID().toString();

    private void confirm() {
        when(template.invoke(any())).thenAnswer(i -> ((RabbitOperations.OperationsCallback<?>) i.getArgument(0)).doInRabbit(operations));
    }

    private Message original() {
        var properties = new MessageProperties();
        properties.setHeader("documentId", id);
        properties.setHeader("schemaVersion", "1");
        return new Message("private document text".getBytes(StandardCharsets.UTF_8), properties);
    }

    @Test void publishesPersistentStatusAndConfirmsBeforeReturning() {
        confirm();
        publisher.publish(id, "SUMMARIZING");
        var captor = org.mockito.ArgumentCaptor.forClass(Message.class);
        var order = inOrder(operations);
        order.verify(operations).send(eq(""), eq("processing"), captor.capture());
        order.verify(operations).waitForConfirmsOrDie(5000);
        var m = captor.getValue();
        assertThat(new String(m.getBody(), StandardCharsets.UTF_8)).isEqualTo("SUMMARIZING");
        assertThat(m.getMessageProperties().getDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
        assertThat(m.getMessageProperties().getHeaders()).containsEntry("documentId", id).containsEntry("schemaVersion", "1");
    }

    @Test void terminalFailureIsPublishedBeforeRejectingOriginal() {
        confirm();
        assertThatThrownBy(() -> publisher.rejectWithStatus(original(), "SUMMARY_FAILED"))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class).hasNoCause();
        var captor = org.mockito.ArgumentCaptor.forClass(Message.class);
        verify(operations).send(eq(""), eq("processing"), captor.capture());
        assertThat(new String(captor.getValue().getBody(), StandardCharsets.UTF_8)).isEqualTo("SUMMARY_FAILED");
    }

    @Test void failureToPublishTerminalStatusPreservesOriginalForRedelivery() {
        when(template.invoke(any())).thenThrow(new AmqpException("private broker details"));
        assertThatThrownBy(() -> publisher.rejectWithStatus(original(), "SUMMARY_FAILED"))
                .isInstanceOf(ImmediateRequeueAmqpException.class).hasNoCause();
    }

    @Test void malformedDocumentReferenceCannotChangeProcessingState() {
        var m = original();
        m.getMessageProperties().setHeader("documentId", "invalid");
        assertThatThrownBy(() -> publisher.rejectWithStatus(m, "SUMMARY_FAILED"))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        verifyNoInteractions(template);
    }
}
