package at.fhtw.swen3.paperless_genai_worker;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.ImmediateRequeueAmqpException;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class ProcessingStatusPublisher {
    private final RabbitTemplate template;
    private final String queue;

    public ProcessingStatusPublisher(RabbitTemplate template, @Value("${paperless.processing.queue}") String queue) {
        this.template = template;
        this.queue = queue;
    }

    public void publish(String id, String status) {
        var properties = new MessageProperties();
        properties.setContentType("text/plain");
        properties.setContentEncoding("UTF-8");
        properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        properties.setHeader("documentId", id);
        properties.setHeader("schemaVersion", "1");
        var message = new Message(status.getBytes(StandardCharsets.UTF_8), properties);
        try {
            template.invoke(operations -> {
                operations.send("", queue, message);
                operations.waitForConfirmsOrDie(5000);
                return null;
            });
        } catch (AmqpException ex) {
            throw new IllegalStateException("Could not publish processing status");
        }
    }

    public void rejectWithStatus(Message message, String status) {
        String id = null;
        try {
            var rawId = (String) message.getMessageProperties().getHeaders().get("documentId");
            if (UUID.fromString(rawId).toString().equals(rawId)
                    && "1".equals(message.getMessageProperties().getHeaders().get("schemaVersion"))) id = rawId;
        } catch (RuntimeException ignored) {
            // Invalid messages cannot be attributed to a document.
        }
        if (id != null) {
            try {
                publish(id, status);
            } catch (RuntimeException ex) {
                // Preserve the original delivery until its terminal status can be confirmed.
                throw new ImmediateRequeueAmqpException("Could not publish terminal processing status");
            }
        }
        LoggerFactory.getLogger(getClass()).error("Processing failed ({}); routing message to dead-letter queue", status);
        // Never log the body or attach the original exception: either may contain document text.
        throw new AmqpRejectAndDontRequeueException("Document processing failed");
    }
}
