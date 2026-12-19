package at.fhtw.swen3.paperless_rest.document.controller;

import at.fhtw.swen3.paperless_rest.document.models.DocumentModel;
import at.fhtw.swen3.paperless_rest.document.exception.DocumentNotFoundException;
import at.fhtw.swen3.paperless_rest.document.exception.InvalidDocumentException;
import at.fhtw.swen3.paperless_rest.document.service.DocumentService;
import at.fhtw.swen3.paperless_rest.document.mapper.DocumentDtoMapperImpl;
import at.fhtw.swen3.paperless_rest.common.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.context.annotation.Import;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;

// Prüft die HTTP-Antworten mit einem simulierten Dokumentservice.
@WebMvcTest(DocumentController.class)
@Import({DocumentDtoMapperImpl.class, SecurityConfig.class})
@WithMockUser
class DocumentControllerTest {

    @MockitoBean
    private at.fhtw.swen3.paperless_rest.document.service.DocumentSearchService documentSearchService;

    @Test void searchReturnsMatchingDocuments() throws Exception {
        when(documentSearchService.search("Hello")).thenReturn(java.util.List.of(sampleDocument()));
        mockMvc.perform(get("/api/v1/documents").param("query", "Hello"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(DOCUMENT_ID.toString()));
    }

    @Test void searchFailureReturnsServiceUnavailable() throws Exception {
        when(documentSearchService.search("Hello")).thenThrow(
                new at.fhtw.swen3.paperless_rest.document.service.DocumentSearchException());
        mockMvc.perform(get("/api/v1/documents").param("query", "Hello"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void getReturnsStoredSummary() throws Exception {
        DocumentModel document = sampleDocument();
        document.setSummary("Die Rechnung enthält drei Positionen.");
        when(documentService.getDocument(DOCUMENT_ID)).thenReturn(document);
        mockMvc.perform(get("/api/v1/documents/{id}", DOCUMENT_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary").value("Die Rechnung enthält drei Positionen."));
    }

    // Prüft den Lösch-Endpunkt und die Weitergabe der Dokument-ID.
    @Test
    void deleteReturnsNoContent() throws Exception {
        mockMvc.perform(delete("/api/v1/documents/{id}", DOCUMENT_ID))
                .andExpect(status().isNoContent());
        org.mockito.Mockito.verify(documentService).deleteDocument(DOCUMENT_ID);
    }

    // Prüft, dass Löschen ohne Anmeldung abgewiesen wird.
    @Test
    @WithAnonymousUser
    void deleteRequiresAuthentication() throws Exception {
        mockMvc.perform(delete("/api/v1/documents/{id}", DOCUMENT_ID))
                .andExpect(status().isUnauthorized());
        org.mockito.Mockito.verifyNoInteractions(documentService);
    }

    // Prüft, dass eine ungültige ID nicht an den Service weitergegeben wird.
    @Test
    void deleteRejectsInvalidId() throws Exception {
        mockMvc.perform(delete("/api/v1/documents/{id}", "not-a-uuid"))
                .andExpect(status().isBadRequest());
        org.mockito.Mockito.verifyNoInteractions(documentService);
    }

    private static final UUID DOCUMENT_ID = UUID.randomUUID();
    private static final UUID MISSING_ID = UUID.randomUUID();

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private DocumentService documentService;

    private static DocumentModel sampleDocument() {
        DocumentModel document = new DocumentModel();
        document.setId(DOCUMENT_ID);
        document.setFilename("HelloWorld.pdf");
        document.setContentType("application/pdf");
        document.setSize(7L);
        document.setUploadedAt(Instant.parse("2026-01-01T10:00:00Z"));
        return document;
    }

    // Prüft Status 201 und die zurückgegebenen Dokumentdaten beim Upload.
    @Test
    void uploadReturnsCreatedWithDocumentMetadata() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "HelloWorld.pdf", "application/pdf", "content".getBytes());
        when(documentService.uploadDocument(any(), any(byte[].class))).thenReturn(sampleDocument());

        mockMvc.perform(multipart("/api/v1/documents").file(file))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(DOCUMENT_ID.toString()))
                .andExpect(jsonPath("$.filename").value("HelloWorld.pdf"));
    }

    // Prüft Status 400 bei ungültigen Dokumentangaben.
    @Test
    void uploadReturnsBadRequestWhenDocumentMetadataIsInvalid() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "", "application/pdf", new byte[0]);
        when(documentService.uploadDocument(any(), any(byte[].class)))
                .thenThrow(new InvalidDocumentException("Document filename must not be blank"));

        mockMvc.perform(multipart("/api/v1/documents").file(file))
                .andExpect(status().isBadRequest());
    }

    // Prüft Status 503 und eine allgemeine Meldung bei einem OCR-Versandfehler.
    @Test
    void uploadReturnsServiceUnavailableWhenOcrSubmissionFails() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "scan.pdf", "application/pdf", new byte[]{1});
        when(documentService.uploadDocument(any(), any(byte[].class)))
                .thenThrow(new at.fhtw.swen3.paperless_rest.document.exception.OcrSubmissionException(
                        new RuntimeException("internal broker credentials")));

        mockMvc.perform(multipart("/api/v1/documents").file(file))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().string("OCR service unavailable. Please try again later."));
    }

    // Prüft, dass Datenbankfehler Status 503 liefern und keine internen Details verraten.
    @Test
    void getReturnsServiceUnavailableWithoutDatabaseDetails() throws Exception {
        when(documentService.getDocument(DOCUMENT_ID))
                .thenThrow(new at.fhtw.swen3.paperless_rest.common.persistence.PersistenceOperationException(
                        "internal SQL details", new RuntimeException("database credentials")));

        mockMvc.perform(get("/api/v1/documents/{id}", DOCUMENT_ID))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().string("Document storage unavailable. Please try again later."));
    }

    // Prüft Status 500, wenn der Dateiinhalt nicht gelesen werden kann.
    @Test
    void uploadReturnsInternalServerErrorWhenFileCannotBeRead() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "scan.pdf", "application/pdf", new byte[]{1}) {
            @Override
            public byte[] getBytes() throws java.io.IOException {
                throw new java.io.IOException("internal disk path");
            }
        };

        mockMvc.perform(multipart("/api/v1/documents").file(file))
                .andExpect(status().isInternalServerError())
                .andExpect(content().string("Could not read the uploaded file."));
        org.mockito.Mockito.verifyNoInteractions(documentService);
    }

    // Prüft Status 200 und die Metadaten eines vorhandenen Dokuments.
    @Test
    void getReturnsDocumentWhenFound() throws Exception {
        when(documentService.getDocument(eq(DOCUMENT_ID))).thenReturn(sampleDocument());

        mockMvc.perform(get("/api/v1/documents/{id}", DOCUMENT_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.filename").value("HelloWorld.pdf"));
    }

    // Prüft Status 404 für ein fehlendes Dokument.
    @Test
    void getReturnsNotFoundWhenMissing() throws Exception {
        when(documentService.getDocument(eq(MISSING_ID))).thenThrow(new DocumentNotFoundException(MISSING_ID));

        mockMvc.perform(get("/api/v1/documents/{id}", MISSING_ID))
                .andExpect(status().isNotFound());
    }

    // Prüft Status 400 für eine ungültige Dokument-ID.
    @Test
    void getReturnsBadRequestWhenIdIsInvalid() throws Exception {
        mockMvc.perform(get("/api/v1/documents/{id}", "not-a-uuid"))
                .andExpect(status().isBadRequest());
    }

    // Prüft, dass eine nicht angemeldete Anfrage mit Status 401 abgewiesen wird.
    @Test
    @WithAnonymousUser
    void requestWithoutTokenIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/documents/{id}", DOCUMENT_ID))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void uploadReturns503WhenOriginalStorageFails() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "scan.pdf", "application/pdf", new byte[]{1});
        when(documentService.uploadDocument(any(), any(byte[].class)))
            .thenThrow(new at.fhtw.swen3.paperless_rest.document.storage.DocumentStorageException("private endpoint", null));
        mockMvc.perform(multipart("/api/v1/documents").file(file))
            .andExpect(status().isServiceUnavailable())
            .andExpect(content().string("Document storage unavailable. Please try again later."));
    }
}
