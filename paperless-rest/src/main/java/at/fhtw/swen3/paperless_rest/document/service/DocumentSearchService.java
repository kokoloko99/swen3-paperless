package at.fhtw.swen3.paperless_rest.document.service;

import at.fhtw.swen3.paperless_rest.document.exception.InvalidDocumentException;
import at.fhtw.swen3.paperless_rest.document.models.DocumentModel;
import at.fhtw.swen3.paperless_rest.document.persistence.DocumentPersistence;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

@Service
public class DocumentSearchService {
    private final DocumentPersistence documents;
    private final URI endpoint;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final JsonMapper json = new JsonMapper();

    public DocumentSearchService(DocumentPersistence documents,
            @Value("${paperless.elasticsearch.url}") String url,
            @Value("${paperless.elasticsearch.index}") String index) {
        this.documents = documents;
        this.endpoint = URI.create(url + "/" + index + "/_search");
    }

    public List<DocumentModel> search(String query) {
        if (query.isBlank() || query.length() > 200) {
            throw new InvalidDocumentException("Search term must contain 1 to 200 characters");
        }
        String body = json.writeValueAsString(Map.of("size", 50, "query", Map.of("multi_match",
                Map.of("query", query.strip(), "fields", List.of("text", "filename")))));
        var request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
        try {
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            // Before the first indexed document there is no index yet.
            if (response.statusCode() == 404
                    && "index_not_found_exception".equals(json.readTree(response.body()).path("error").path("type").asString())) {
                return List.of();
            }
            if (response.statusCode() != 200) throw new DocumentSearchException();
            var hits = json.readTree(response.body()).path("hits").path("hits");
            if (!hits.isArray()) throw new DocumentSearchException();
            var results = new ArrayList<DocumentModel>();
            for (var hit : hits) {
                // Skip stale index entries for documents deleted from PostgreSQL.
                documents.findById(UUID.fromString(hit.path("_id").asString())).ifPresent(results::add);
            }
            return results;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new DocumentSearchException();
        } catch (IOException | RuntimeException ex) {
            throw new DocumentSearchException();
        }
    }
}
