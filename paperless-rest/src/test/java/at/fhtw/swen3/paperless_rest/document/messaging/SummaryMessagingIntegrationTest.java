package at.fhtw.swen3.paperless_rest.document.messaging;

import at.fhtw.swen3.paperless_rest.document.persistence.entity.Document;
import at.fhtw.swen3.paperless_rest.document.persistence.repository.DocumentRepository;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.retry.initial-interval=100ms",
        "paperless.summary.queue=sprint5.summary"})
@AutoConfigureMockMvc
@WithMockUser
@Testcontainers
class SummaryMessagingIntegrationTest {
    @Container @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");
    @Container
    static RabbitMQContainer rabbit = new RabbitMQContainer(DockerImageName.parse("rabbitmq:4-management"));

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.rabbitmq.host", rabbit::getHost);
        registry.add("spring.rabbitmq.port", rabbit::getAmqpPort);
        registry.add("spring.rabbitmq.username", rabbit::getAdminUsername);
        registry.add("spring.rabbitmq.password", rabbit::getAdminPassword);
    }

    @Autowired RabbitTemplate template;
    @Autowired DocumentRepository repository;
    @Autowired MockMvc mvc;

    @Test void failureIsVisibleThroughRestAndCannotOverwriteALaterSuccess() throws Exception {
        var document = new Document();
        document.setFilename("status.pdf");
        document.setSize(1);
        UUID id = repository.saveAndFlush(document).getId();
        mvc.perform(get("/api/v1/documents/{id}", id))
                .andExpect(jsonPath("$.processingStatus").value("PROCESSING"));
        var properties = new MessageProperties();
        properties.setContentType("text/plain");
        properties.setHeader("documentId", id.toString());
        properties.setHeader("schemaVersion", "1");
        properties.setHeader("processingFailed", true);
        var failure = new Message(new byte[0], properties);
        template.send("sprint5.summary", failure);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(repository.findById(id).orElseThrow().getProcessingStatus()).isEqualTo("FAILED"));
        mvc.perform(get("/api/v1/documents/{id}", id))
                .andExpect(jsonPath("$.processingStatus").value("FAILED"));
        send(id, "Recovered summary");
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(repository.findById(id).orElseThrow().getProcessingStatus()).isEqualTo("COMPLETED"));
        template.send("sprint5.summary", failure);
        // A following message proves the preceding failure was consumed before checking the result.
        var next = new Document();
        next.setFilename("barrier.pdf");
        next.setSize(1);
        UUID nextId = repository.saveAndFlush(next).getId();
        send(nextId, "Barrier");
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(repository.findById(nextId).orElseThrow().getSummary()).isEqualTo("Barrier"));
        mvc.perform(get("/api/v1/documents/{id}", id))
                .andExpect(jsonPath("$.processingStatus").value("COMPLETED"))
                .andExpect(jsonPath("$.summary").value("Recovered summary"));
    }

    @Test void fullCommentStoryCreatesReadsAndDeletesCommentsForAnExistingDocument() throws Exception {
        var document = new Document();
        document.setFilename("comment-story.pdf");
        document.setSize(1);
        UUID id = repository.saveAndFlush(document).getId();
        String path = "/api/v1/documents/" + id + "/comments";

        mvc.perform(get(path)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        String response = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"author\":\"Anna\",\"text\":\"Rechnung geprüft.\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.author").value("Anna"))
                .andExpect(jsonPath("$.text").value("Rechnung geprüft."))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        String commentId = new tools.jackson.databind.json.JsonMapper().readTree(response).path("id").asString();
        mvc.perform(get(path)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(commentId));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(path + "/" + commentId))
                .andExpect(status().isNoContent());
        mvc.perform(get(path)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        // The entire story uses real HTTP controllers, services and PostgreSQL persistence.
        assertThat(repository.existsById(id)).isTrue();
    }

    @Test void unsupportedUploadIsRejectedBeforeDocumentCreation() throws Exception {
        long count = repository.count();
        var file = new org.springframework.mock.web.MockMultipartFile("file", "unsupported.txt", "text/plain", "test".getBytes());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/v1/documents").file(file))
                .andExpect(status().isBadRequest());
        assertThat(repository.count()).isEqualTo(count);
    }

    private void send(UUID id, String text) {
        var properties = new MessageProperties();
        properties.setContentType("text/plain");
        properties.setHeader("documentId", id.toString());
        properties.setHeader("schemaVersion", "1");
        template.send("sprint5.summary", new Message(text.getBytes(StandardCharsets.UTF_8), properties));
    }

    @Test void queueResultIsCommittedToPostgresAndAvailableInRestResponse() throws Exception {
        var document = new Document();
        document.setFilename("summary.pdf");
        document.setSize(1);
        UUID id = repository.saveAndFlush(document).getId();
        mvc.perform(get("/api/v1/documents/{id}", id))
                .andExpect(status().isOk()).andExpect(jsonPath("$.summary").isEmpty());
        send(id, "Drei Rechnungspositionen.");
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(repository.findById(id).orElseThrow().getSummary()).isEqualTo("Drei Rechnungspositionen."));
        mvc.perform(get("/api/v1/documents/{id}", id))
                .andExpect(status().isOk()).andExpect(jsonPath("$.summary").value("Drei Rechnungspositionen."));
    }

    @Test void lateResultForDeletedDocumentIsRetainedInDeadLetterQueue() {
        var document = new Document();
        document.setFilename("deleted.pdf");
        document.setSize(1);
        UUID id = repository.saveAndFlush(document).getId();
        repository.deleteById(id);
        send(id, "Late summary");
        var failed = template.receive("sprint5.summary.dead", 10000);
        assertThat(failed).isNotNull();
        assertThat(failed.getMessageProperties().getHeaders()).containsEntry("documentId", id.toString());
        assertThat(repository.findById(id)).isEmpty();
    }
}
