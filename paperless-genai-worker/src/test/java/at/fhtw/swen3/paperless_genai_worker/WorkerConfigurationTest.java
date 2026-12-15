package at.fhtw.swen3.paperless_genai_worker;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Queue;
import static org.assertj.core.api.Assertions.*;

class WorkerConfigurationTest {
    @Test void declaresDurableQueuesAndDeadLetterRoutes() {
        var config = new WorkerConfiguration();
        var queues = config.workerQueues("genai", "summary").getDeclarablesByType(Queue.class);
        assertThat(queues).hasSize(4).allMatch(Queue::isDurable);
        assertThat(queues.get(0).getArguments()).containsEntry("x-dead-letter-routing-key", "genai.dead");
        assertThat(queues.get(2).getArguments()).containsEntry("x-dead-letter-routing-key", "summary.dead");
        try (var client = config.geminiHttpClient()) {
            assertThat(client.connectTimeout()).contains(java.time.Duration.ofSeconds(10));
        }
    }
}
