package at.fhtw.swen3.paperless_genai_worker;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.core.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class RabbitMqSummaryPublisherTest {
    @Test void publishesPersistentUtf8SummaryAndWaitsForBrokerConfirmation() {
        RabbitTemplate template = mock(RabbitTemplate.class);
        RabbitOperations operations = mock(RabbitOperations.class);
        when(template.invoke(any())).thenAnswer(i -> ((RabbitOperations.OperationsCallback<?>) i.getArgument(0)).doInRabbit(operations));
        new RabbitMqSummaryPublisher(template, "summary").publish("id", "Zusammenfassung €");
        var captor = org.mockito.ArgumentCaptor.forClass(Message.class);
        var order = inOrder(operations);
        order.verify(operations).send(eq(""), eq("summary"), captor.capture());
        order.verify(operations).waitForConfirmsOrDie(5000);
        var message = captor.getValue();
        assertThat(new String(message.getBody(), StandardCharsets.UTF_8)).isEqualTo("Zusammenfassung €");
        assertThat(message.getMessageProperties().getDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
        assertThat(message.getMessageProperties().getHeaders()).containsEntry("documentId", "id").containsEntry("schemaVersion", "1");
    }

    @Test void brokerFailurePropagatesWithoutExposingDetails() {
        var template = mock(RabbitTemplate.class);
        when(template.invoke(any())).thenThrow(new AmqpException("private broker details"));
        assertThatThrownBy(() -> new RabbitMqSummaryPublisher(template, "summary").publish("id", "summary"))
                .isInstanceOf(ProcessingException.class).hasMessage("Could not publish summary");
    }
}
