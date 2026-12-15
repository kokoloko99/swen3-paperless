package at.fhtw.swen3.paperless_ocr_worker;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Queue;
import static org.assertj.core.api.Assertions.*;
class WorkerConfigurationTest {
    @Test void bindsIndexingAndGenaiToDurableFanoutExchange() {
        var routes = new WorkerConfiguration().resultRoutes("ocr.results", "index", "genai");
        var exchanges = routes.getDeclarablesByType(org.springframework.amqp.core.FanoutExchange.class);
        assertThat(exchanges).hasSize(1);
        assertThat(exchanges.getFirst().isDurable()).isTrue();
        var bindings = routes.getDeclarablesByType(org.springframework.amqp.core.Binding.class);
        assertThat(bindings).extracting(org.springframework.amqp.core.Binding::getDestination)
                .containsExactlyInAnyOrder("index", "genai");
        assertThat(bindings).allMatch(b -> b.getExchange().equals("ocr.results"));
        var queues = routes.getDeclarablesByType(Queue.class);
        assertThat(queues).hasSize(2).allMatch(Queue::isDurable);
        assertThat(queues.getFirst().getArguments()).containsEntry("x-dead-letter-routing-key", "genai.dead");
    }
    @Test void declaresDurableQueueWithDeadLetterRoute() {
        var queues = new WorkerConfiguration().workerQueues("paperless.ocr.v5", "paperless.indexing.v1").getDeclarablesByType(Queue.class);
        assertThat(queues).hasSize(4);
        assertThat(queues.getFirst().isDurable()).isTrue();
        assertThat(queues.getFirst().getArguments()).containsEntry("x-dead-letter-exchange", "")
            .containsEntry("x-dead-letter-routing-key", "paperless.ocr.v5.dead");
        assertThat(queues.get(1).getName()).isEqualTo("paperless.ocr.v5.dead");
        assertThat(queues.get(1).isDurable()).isTrue();
    }
}
