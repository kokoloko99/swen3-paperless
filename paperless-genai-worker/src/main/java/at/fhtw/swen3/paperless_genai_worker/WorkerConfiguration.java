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
    MessageRecoverer safeMessageRecoverer(ProcessingStatusPublisher statusPublisher) {
        return (message, cause) -> statusPublisher.rejectWithStatus(message, "SUMMARY_FAILED");
    }

    @Bean
    Declarables processingQueues(@Value("${paperless.processing.queue}") String name) {
        return new Declarables(QueueBuilder.durable(name).deadLetterExchange("")
                .deadLetterRoutingKey(name + ".dead").build(), QueueBuilder.durable(name + ".dead").build());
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
