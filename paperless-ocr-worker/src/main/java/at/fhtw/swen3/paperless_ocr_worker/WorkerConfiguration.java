package at.fhtw.swen3.paperless_ocr_worker;

import io.minio.MinioClient;
import org.springframework.amqp.core.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class WorkerConfiguration {
    @Bean
    org.springframework.amqp.rabbit.retry.MessageRecoverer safeMessageRecoverer(org.springframework.amqp.rabbit.core.RabbitTemplate template,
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
    Declarables summaryQueues(@Value("${paperless.summary.queue}") String name) {
        return new Declarables(QueueBuilder.durable(name).deadLetterExchange("")
                .deadLetterRoutingKey(name + ".dead").build(), QueueBuilder.durable(name + ".dead").build());
    }

    @Bean
    org.springframework.boot.amqp.autoconfigure.RabbitListenerRetrySettingsCustomizer retrySettings() {
        return settings -> settings.getExceptionExcludes().add(org.springframework.amqp.AmqpRejectAndDontRequeueException.class);
    }

    @Bean
    Declarables resultRoutes(@Value("${paperless.ocr.result-exchange}") String exchangeName,
                            @Value("${paperless.indexing.queue}") String indexingQueue,
                            @Value("${paperless.genai.queue}") String genaiQueue) {
        var exchange = new FanoutExchange(exchangeName, true, false);
        var queue = QueueBuilder.durable(genaiQueue).deadLetterExchange("")
                .deadLetterRoutingKey(genaiQueue + ".dead").build();
        return new Declarables(exchange, queue, QueueBuilder.durable(genaiQueue + ".dead").build(),
                new Binding(indexingQueue, Binding.DestinationType.QUEUE, exchangeName, "", null),
                BindingBuilder.bind(queue).to(exchange));
    }

    @Bean
    MinioClient minioClient(@Value("${paperless.minio.url}") String url,
                           @Value("${paperless.minio.access-key}") String accessKey,
                           @Value("${paperless.minio.secret-key}") String secretKey) {
        return MinioClient.builder().endpoint(url).credentials(accessKey, secretKey).build();
    }

    @Bean
    Declarables workerQueues(@Value("${paperless.ocr.queue}") String queue,
            @Value("${paperless.indexing.queue}") String indexingQueue) {
        // Default exchange routes rejected messages to the durable dead-letter queue.
        return new Declarables(QueueBuilder.durable(queue).deadLetterExchange("").deadLetterRoutingKey(queue + ".dead").build(),
                QueueBuilder.durable(queue + ".dead").build(),
                QueueBuilder.durable(indexingQueue).deadLetterExchange("").deadLetterRoutingKey(indexingQueue + ".dead").build(),
                QueueBuilder.durable(indexingQueue + ".dead").build());
    }
}
