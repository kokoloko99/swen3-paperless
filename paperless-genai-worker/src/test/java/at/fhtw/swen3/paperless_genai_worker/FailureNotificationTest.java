package at.fhtw.swen3.paperless_genai_worker;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.*;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.core.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class FailureNotificationTest {
    private final RabbitTemplate template = mock(RabbitTemplate.class);
    private final RabbitOperations operations = mock(RabbitOperations.class);
    private final String id = UUID.randomUUID().toString();

    private Message original() {
        var properties = new MessageProperties();
        properties.setHeader("documentId", id);
        return new Message("private document text".getBytes(java.nio.charset.StandardCharsets.UTF_8), properties);
    }

    @Test void confirmsEmptyFailureNotificationBeforeDeadLetteringOriginal() {
        when(template.invoke(any())).thenAnswer(i ->
                ((RabbitOperations.OperationsCallback<?>) i.getArgument(0)).doInRabbit(operations));
        var recoverer = new WorkerConfiguration().safeMessageRecoverer(template, "summary");
        assertThatThrownBy(() -> recoverer.recover(original(), new RuntimeException()))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        var captured = org.mockito.ArgumentCaptor.forClass(Message.class);
        var order = inOrder(operations);
        order.verify(operations).send(eq(""), eq("summary"), captured.capture());
        order.verify(operations).waitForConfirmsOrDie(5000);
        assertThat(captured.getValue().getBody()).isEmpty();
        assertThat(captured.getValue().getMessageProperties().getDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
        assertThat(captured.getValue().getMessageProperties().getHeaders())
                .containsEntry("documentId", id).containsEntry("processingFailed", true);
    }

    @Test void preservesOriginalForRedeliveryIfNotificationCannotBeConfirmed() {
        when(template.invoke(any())).thenThrow(new AmqpException("offline"));
        var recoverer = new WorkerConfiguration().safeMessageRecoverer(template, "summary");
        assertThatThrownBy(() -> recoverer.recover(original(), new RuntimeException()))
                .isInstanceOf(ImmediateRequeueAmqpException.class);
    }
}
