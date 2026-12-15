package at.fhtw.swen3.paperless_rest.document.messaging;

import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.retry.MessageRecoverer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.amqp.autoconfigure.RabbitListenerRetrySettingsCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// Konfiguriert OCR-Aufträge und den Empfang der Zusammenfassungen.
@Configuration
public class RabbitMqConfiguration {
    @Bean
    public Declarables processingQueues(@Value("${paperless.processing.queue}") String name) {
        return new Declarables(QueueBuilder.durable(name).deadLetterExchange("")
                .deadLetterRoutingKey(name + ".dead").build(), QueueBuilder.durable(name + ".dead").build());
    }

    @Bean
    public RabbitListenerRetrySettingsCustomizer summaryRetrySettings() {
        return settings -> settings.getExceptionExcludes().add(AmqpRejectAndDontRequeueException.class);
    }

    @Bean
    public MessageRecoverer safeSummaryRecoverer() {
        return (message, cause) -> {
            LoggerFactory.getLogger(RabbitMqConfiguration.class)
                    .error("Summary processing failed; routing message to dead-letter queue");
            throw new AmqpRejectAndDontRequeueException("Summary processing failed");
        };
    }

    @Bean
    public Declarables summaryQueues(@Value("${paperless.summary.queue}") String name) {
        return new Declarables(
                QueueBuilder.durable(name).deadLetterExchange("")
                        .deadLetterRoutingKey(name + ".dead").build(),
                QueueBuilder.durable(name + ".dead").build());
    }

    // Legt eine dauerhafte Queue an, die einen Neustart von RabbitMQ übersteht.
    @Bean
    public Queue ocrQueue(@Value("${paperless.ocr.queue}") String queueName) {
        return QueueBuilder.durable(queueName)
                .deadLetterExchange("").deadLetterRoutingKey(queueName + ".dead").build();
    }
}
