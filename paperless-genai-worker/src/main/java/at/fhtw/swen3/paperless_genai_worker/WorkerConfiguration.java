package at.fhtw.swen3.paperless_genai_worker;

import java.net.http.HttpClient;
import java.time.Duration;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.retry.MessageRecoverer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.amqp.autoconfigure.RabbitListenerRetrySettingsCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class WorkerConfiguration {
    @Bean
    RabbitListenerRetrySettingsCustomizer retrySettings() {
        return settings -> settings.getExceptionExcludes().add(AmqpRejectAndDontRequeueException.class);
    }

    @Bean
    MessageRecoverer safeMessageRecoverer(org.springframework.amqp.rabbit.core.RabbitTemplate template,
            @Value("${paperless.summary.queue}") String summaryQueue) {
        return (message, cause) -> {
            Object id = message.getMessageProperties().getHeaders().get("documentId");
            // Invalid references cannot be associated with a document.
            if (id instanceof String value && value.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) {
                var failure = MessageBuilder.withBody(new byte[0]).setContentType("text/plain")
                        .setDeliveryMode(MessageDeliveryMode.PERSISTENT).setHeader("documentId", value)
                        .setHeader("schemaVersion", "1").setHeader("processingFailed", true).build();
                try {
                    template.invoke(operations -> {
                        operations.send("", summaryQueue, failure);
                        operations.waitForConfirmsOrDie(5000);
                        return null;
                    });
                } catch (RuntimeException ex) {
                    // Retain the original delivery if its failure notification could not be sent.
                    throw new org.springframework.amqp.ImmediateRequeueAmqpException("Failure notification unavailable");
                }
            }
            org.slf4j.LoggerFactory.getLogger(WorkerConfiguration.class)
                    .error("Processing failed; routing message to dead-letter queue");
            throw new org.springframework.amqp.AmqpRejectAndDontRequeueException("Processing failed");
        };
    }

    @Bean
    HttpClient geminiHttpClient() {
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    @Bean
    Declarables workerQueues(@Value("${paperless.genai.queue}") String genai,
                            @Value("${paperless.summary.queue}") String summary) {
        return new Declarables(queue(genai), QueueBuilder.durable(genai + ".dead").build(),
                queue(summary), QueueBuilder.durable(summary + ".dead").build());
    }

    private Queue queue(String name) {
        return QueueBuilder.durable(name).deadLetterExchange("").deadLetterRoutingKey(name + ".dead").build();
    }
}
