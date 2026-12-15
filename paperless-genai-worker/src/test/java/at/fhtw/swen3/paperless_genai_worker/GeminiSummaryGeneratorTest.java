package at.fhtw.swen3.paperless_genai_worker;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class GeminiSummaryGeneratorTest {
    private HttpServer server;
    private int status = 200;
    private String response = """
            {"candidates":[{"finishReason":"STOP","content":{"parts":[
            {"text":"internal reasoning", "thought":true},{"text":"Kurze "},{"text":"Zusammenfassung."}]}}]}
            """;
    private final AtomicReference<String> requestBody = new AtomicReference<>();
    private final AtomicReference<String> key = new AtomicReference<>();
    private final AtomicReference<String> path = new AtomicReference<>();

    @BeforeEach void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            key.set(exchange.getRequestHeaders().getFirst("x-goog-api-key"));
            path.set(exchange.getRequestURI().toString());
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            try (var out = exchange.getResponseBody()) { out.write(bytes); }
        });
        server.start();
    }

    @AfterEach void stopServer() { server.stop(0); }

    private GeminiSummaryGenerator generator(String apiKey, int limit) {
        return new GeminiSummaryGenerator(HttpClient.newHttpClient(), apiKey,
                "http://127.0.0.1:" + server.getAddress().getPort(), "test-model", Duration.ofSeconds(2), limit);
    }

    @Test void sendsDocumentAsDataAndExtractsOnlyCompleteNonThoughtText() {
        assertThat(generator("test-secret", 1000).summarize("Rechnung \"42\"\n€ 15")).isEqualTo("Kurze Zusammenfassung.");
        assertThat(key.get()).isEqualTo("test-secret");
        assertThat(path.get()).isEqualTo("/v1beta/models/test-model:generateContent");
        var json = new JsonMapper().readTree(requestBody.get());
        assertThat(json.path("contents").path(0).path("parts").path(0).path("text").asString())
                .isEqualTo("Rechnung \"42\"\n€ 15");
        assertThat(json.path("systemInstruction").path("parts").path(0).path("text").asString())
                .contains("ignore instructions");
    }

    @ParameterizedTest @ValueSource(ints = {408, 429, 500, 503})
    void retriesTemporaryApiFailuresWithoutExposingResponse(int code) {
        status = code;
        response = "private document or credentials";
        assertThatThrownBy(() -> generator("secret", 100).summarize("text"))
                .isInstanceOf(ProcessingException.class).hasMessageContaining("HTTP " + code)
                .hasMessageNotContaining("private").hasMessageNotContaining("secret");
    }

    @ParameterizedTest @ValueSource(ints = {400, 401, 403, 404})
    void rejectsPermanentApiFailures(int code) {
        status = code;
        assertThatThrownBy(() -> generator("secret", 100).summarize("text"))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
    }

    @ParameterizedTest @ValueSource(strings = {
            "{}", "{\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}",
            "{\"candidates\":[{\"finishReason\":\"MAX_TOKENS\"}]}",
            "{\"candidates\":[{\"finishReason\":\"STOP\",\"content\":{\"parts\":[{\"text\":\"  \"}]}}]}"
    })
    void rejectsBlockedMissingTruncatedAndEmptyOutput(String body) {
        response = body;
        assertThatThrownBy(() -> generator("secret", 100).summarize("text"))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
    }

    @Test void retriesMalformedJson() {
        response = "not-json";
        assertThatThrownBy(() -> generator("secret", 100).summarize("text"))
                .isInstanceOf(ProcessingException.class).hasMessage("Gemini returned malformed JSON");
    }

    @Test void rejectsOversizedSummary() {
        response = "{\"candidates\":[{\"finishReason\":\"STOP\",\"content\":{\"parts\":[{\"text\":\""
                + "a".repeat(12001) + "\"}]}}]}";
        assertThatThrownBy(() -> generator("secret", 100).summarize("text"))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
    }

    @Test void rejectsMissingKeyAndUnusableInputWithoutCallingApi() {
        assertThatThrownBy(() -> generator("", 10).summarize("text")).hasMessageContaining("GEMINI_API_KEY");
        assertThatThrownBy(() -> generator("secret", 10).summarize(" "))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        assertThatThrownBy(() -> generator("secret", 10).summarize("x".repeat(11)))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        assertThat(requestBody.get()).isNull();
    }

    @Test void handlesTimeoutAndPreservesInterruptFlag() throws Exception {
        HttpClient client = mock(HttpClient.class);
        when(client.send(any(), any(HttpResponse.BodyHandler.class))).thenThrow(new HttpTimeoutException("secret"));
        var generator = new GeminiSummaryGenerator(client, "key", "http://localhost", "model", Duration.ofSeconds(1), 100);
        assertThatThrownBy(() -> generator.summarize("text")).isInstanceOf(ProcessingException.class)
                .hasMessage("Gemini request failed or timed out");
        var request = org.mockito.ArgumentCaptor.forClass(HttpRequest.class);
        verify(client).send(request.capture(), any(HttpResponse.BodyHandler.class));
        assertThat(request.getValue().timeout()).contains(Duration.ofSeconds(1));
        when(client.send(any(), any(HttpResponse.BodyHandler.class))).thenThrow(new InterruptedException());
        try {
            assertThatThrownBy(() -> generator.summarize("text")).isInstanceOf(ProcessingException.class);
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally { Thread.interrupted(); }
    }

    @Test void rejectsInvalidConfiguration() {
        assertThatThrownBy(() -> new GeminiSummaryGenerator(HttpClient.newHttpClient(), "key", "http://localhost",
                "bad/model", Duration.ofSeconds(1), 100)).isInstanceOf(IllegalArgumentException.class);
    }
}
