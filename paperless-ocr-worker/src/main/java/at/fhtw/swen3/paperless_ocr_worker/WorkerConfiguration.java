package at.fhtw.swen3.paperless_ocr_worker;

import io.minio.MinioClient;
import org.springframework.amqp.core.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class WorkerConfiguration {
    @Bean
    org.springframework.amqp.rabbit.retry.MessageRecoverer safeMessageRecoverer(ProcessingStatusPublisher statusPublisher) {
        return (message, cause) -> statusPublisher.rejectWithStatus(message, "OCR_FAILED");
    }

    @Bean
    org.springframework.boot.amqp.autoconfigure.RabbitListenerRetrySettingsCustomizer retrySettings() {
        return settings -> settings.getExceptionExcludes().add(org.springframework.amqp.AmqpRejectAndDontRequeueException.class);
    }

    @Bean
    Declarables processingQueues(@Value("${paperless.processing.queue}") String name) {
        return new Declarables(QueueBuilder.durable(name).deadLetterExchange("")
                .deadLetterRoutingKey(name + ".dead").build(), QueueBuilder.durable(name + ".dead").build());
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
