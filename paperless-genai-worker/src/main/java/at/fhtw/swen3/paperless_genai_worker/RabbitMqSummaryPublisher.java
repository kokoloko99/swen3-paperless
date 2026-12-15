package at.fhtw.swen3.paperless_genai_worker;

import java.nio.charset.StandardCharsets;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class RabbitMqSummaryPublisher implements SummaryPublisher {
    private final RabbitTemplate template;
    private final String queue;

    public RabbitMqSummaryPublisher(RabbitTemplate template, @Value("${paperless.summary.queue}") String queue) {
        this.template = template;
        this.queue = queue;
    }

    @Override
    public void publish(String documentId, String summary) {
        var p = new MessageProperties();
        p.setMessageId(documentId);
        p.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        p.setContentType("text/plain");
        p.setContentEncoding("UTF-8");
        p.setHeader("documentId", documentId);
        p.setHeader("schemaVersion", "1");
        var message = new Message(summary.getBytes(StandardCharsets.UTF_8), p);
        try {
            template.invoke(operations -> {
                operations.send("", queue, message);
                operations.waitForConfirmsOrDie(5000);
                return null;
            });
        } catch (AmqpException ex) {
            throw new ProcessingException("Could not publish summary");
        }
    }
}
