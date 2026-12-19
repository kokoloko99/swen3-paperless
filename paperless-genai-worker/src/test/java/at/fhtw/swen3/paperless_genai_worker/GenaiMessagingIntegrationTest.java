package at.fhtw.swen3.paperless_genai_worker;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;

@SpringBootTest(properties = {
        "paperless.gemini.api-key=test-key", "paperless.gemini.model=test-model",
        "spring.rabbitmq.listener.simple.retry.initial-interval=100ms"})
@Testcontainers
@org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
class GenaiMessagingIntegrationTest {
    @Container
    static RabbitMQContainer rabbit = new RabbitMQContainer(DockerImageName.parse("rabbitmq:4-management"));
    private static final AtomicInteger calls = new AtomicInteger();
    private static volatile int failuresBeforeSuccess;
    private static volatile int failureStatus;
    private static final HttpServer gemini = startGemini();

    private static HttpServer startGemini() {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                exchange.getRequestBody().readAllBytes();
                int status = calls.incrementAndGet() <= failuresBeforeSuccess ? failureStatus : 200;
                byte[] body = (status == 200 ? """
                        {"candidates":[{"finishReason":"STOP","content":{"parts":[{"text":"Dokumentzusammenfassung."}]}}]}
                        """ : "{}").getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, body.length);
                try (var out = exchange.getResponseBody()) { out.write(body); }
            });
            server.start();
            return server;
        } catch (java.io.IOException ex) { throw new IllegalStateException(ex); }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.rabbitmq.host", rabbit::getHost);
        registry.add("spring.rabbitmq.port", rabbit::getAmqpPort);
        registry.add("spring.rabbitmq.username", rabbit::getAdminUsername);
        registry.add("spring.rabbitmq.password", rabbit::getAdminPassword);
        registry.add("paperless.gemini.base-url", () -> "http://127.0.0.1:" + gemini.getAddress().getPort());
    }

    @Autowired RabbitTemplate template;
    @Autowired RabbitAdmin admin;

    @BeforeEach void reset() {
        for (String queue : java.util.List.of("paperless.genai.v1", "paperless.genai.v1.dead", "paperless.summary.v1")) {
            admin.purgeQueue(queue);
        }
        calls.set(0);
        failuresBeforeSuccess = 0;
        failureStatus = 503;
    }

    @AfterAll static void stopGemini() { gemini.stop(0); }

    private String sendOcrText(String text) {
        String id = UUID.randomUUID().toString();
        var properties = new MessageProperties();
        properties.setContentType("text/plain");
        properties.setHeader("documentId", id);
        properties.setHeader("schemaVersion", "1");
        template.send("paperless.genai.v1", new Message(text.getBytes(StandardCharsets.UTF_8), properties));
        return id;
    }

    @Test void consumesOcrAndPublishesSummaryThroughRealBrokerAndHttp() {
        String id = sendOcrText("Rechnung über drei Positionen.");
        var result = template.receive("paperless.summary.v1", 10000);
        assertThat(result).isNotNull();
        assertThat(new String(result.getBody(), StandardCharsets.UTF_8)).isEqualTo("Dokumentzusammenfassung.");
        assertThat(result.getMessageProperties().getHeaders()).containsEntry("documentId", id);
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test void retriesApiOutageAndRecovers() {
        failuresBeforeSuccess = 2;
        sendOcrText("OCR Text");
        assertThat(template.receive("paperless.summary.v1", 10000)).isNotNull();
        assertThat(calls.get()).isEqualTo(3);
        assertThat(template.receive("paperless.genai.v1.dead")).isNull();
    }

    @Test void exhaustedApiFailureGoesToDeadLetterQueue(org.springframework.boot.test.system.CapturedOutput output) {
        failuresBeforeSuccess = Integer.MAX_VALUE;
        String id = sendOcrText("SENSITIVE-OCR-CONTENT");
        var failed = template.receive("paperless.genai.v1.dead", 10000);
        assertThat(failed).isNotNull();
        assertThat(failed.getMessageProperties().getHeaders()).containsEntry("documentId", id);
        assertThat(calls.get()).isEqualTo(3);
        var notification = template.receive("paperless.summary.v1", 10000);
        assertThat(notification).isNotNull();
        assertThat(notification.getBody()).isEmpty();
        assertThat(notification.getMessageProperties().getHeaders())
                .containsEntry("documentId", id).containsEntry("processingFailed", true);
        assertThat(output.getAll()).doesNotContain("SENSITIVE-OCR-CONTENT");
    }

    @Test void permanentApiFailureIsNotRetried() {
        failureStatus = 401;
        failuresBeforeSuccess = Integer.MAX_VALUE;
        String id = sendOcrText("OCR Text");
        assertThat(template.receive("paperless.genai.v1.dead", 10000)).isNotNull();
        assertThat(calls.get()).isEqualTo(1);
        var notification = template.receive("paperless.summary.v1", 10000);
        assertThat(notification).isNotNull();
        assertThat(notification.getMessageProperties().getHeaders())
                .containsEntry("documentId", id).containsEntry("processingFailed", true);
    }

    @Test void emptyOcrGoesToDeadLetterQueueWithoutApiCall() {
        sendOcrText(" ");
        assertThat(template.receive("paperless.genai.v1.dead", 10000)).isNotNull();
        assertThat(calls.get()).isZero();
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(admin.getQueueInfo("paperless.genai.v1").getMessageCount()).isZero());
    }
}
