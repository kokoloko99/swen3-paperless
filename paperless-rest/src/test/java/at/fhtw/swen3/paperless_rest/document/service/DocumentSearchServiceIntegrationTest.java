package at.fhtw.swen3.paperless_rest.document.service;

import at.fhtw.swen3.paperless_rest.document.exception.InvalidDocumentException;
import at.fhtw.swen3.paperless_rest.document.models.DocumentModel;
import at.fhtw.swen3.paperless_rest.document.persistence.DocumentPersistence;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Testcontainers
class DocumentSearchServiceIntegrationTest {
    @Container static GenericContainer<?> elastic = new GenericContainer<>("docker.elastic.co/elasticsearch/elasticsearch:9.4.1")
            .withEnv("discovery.type", "single-node").withEnv("xpack.security.enabled", "false")
            .withEnv("ES_JAVA_OPTS", "-Xms256m -Xmx256m").withExposedPorts(9200)
            .waitingFor(Wait.forHttp("/").forStatusCode(200)).withStartupTimeout(Duration.ofMinutes(3));
    private final DocumentPersistence documents = mock(DocumentPersistence.class);
    private final String id = UUID.randomUUID().toString();
    private String url;
    private String index;
    private DocumentSearchService search;

    @BeforeEach void prepareIndex() throws Exception {
        url = "http://" + elastic.getHost() + ":" + elastic.getMappedPort(9200);
        index = "documents-" + UUID.randomUUID();
        search = new DocumentSearchService(documents, url, index);
        try (var client = HttpClient.newHttpClient()) {
            var request = HttpRequest.newBuilder(URI.create(url + "/" + index + "/_doc/" + id + "?refresh=true"))
                    .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                    .PUT(HttpRequest.BodyPublishers.ofString("{\"filename\":\"invoice.pdf\",\"text\":\"Hello world invoice\"}")).build();
            assertThat(client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(201);
        }
    }

    @Test void findsOcrTextAndFilenameAndReturnsPersistedMetadata() {
        var document = new DocumentModel();
        document.setId(UUID.fromString(id));
        document.setFilename("invoice.pdf");
        when(documents.findById(document.getId())).thenReturn(Optional.of(document));
        assertThat(search.search("Hello")).containsExactly(document);
        assertThat(search.search("invoice.pdf")).containsExactly(document);
        assertThat(search.search("unrelated")).isEmpty();
    }

    @Test void skipsDeletedDocumentsAndHandlesAnIndexNotCreatedYet() {
        when(documents.findById(UUID.fromString(id))).thenReturn(Optional.empty());
        assertThat(search.search("Hello")).isEmpty();
        assertThat(new DocumentSearchService(documents, url, "not-created").search("Hello")).isEmpty();
    }

    @Test void validatesInputAndTranslatesBackendOutage() {
        assertThatThrownBy(() -> search.search(" ")).isInstanceOf(InvalidDocumentException.class);
        assertThatThrownBy(() -> search.search("x".repeat(201))).isInstanceOf(InvalidDocumentException.class);
        assertThatThrownBy(() -> new DocumentSearchService(documents, "http://127.0.0.1:1", index).search("Hello"))
                .isInstanceOf(DocumentSearchException.class);
    }
}
