package at.fhtw.swen3.paperless_rest.document.service;

import at.fhtw.swen3.paperless_rest.document.exception.DocumentNotFoundException;
import at.fhtw.swen3.paperless_rest.document.exception.OcrSubmissionException;
import at.fhtw.swen3.paperless_rest.document.models.DocumentModel;
import at.fhtw.swen3.paperless_rest.document.persistence.DocumentPersistence;
import at.fhtw.swen3.paperless_rest.document.validation.DocumentValidator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

// Steuert das Speichern von Dokumentdaten und die Übergabe an die OCR-Verarbeitung.
@Service
@RequiredArgsConstructor
@Slf4j
public class DocumentService {

    private final DocumentPersistence documentPersistence;
    private final DocumentValidator documentValidator;
    private final OcrPublisher ocrPublisher;
    private final DocumentStorage documentStorage;

    // Löscht das Dokument und seine Kommentare gemeinsam in einer Transaktion.
    @Transactional
    public void deleteDocument(UUID id) {
        documentPersistence.deleteById(id);
        log.info("Document {} deletion requested, including its comments", id);
    }

    // Speichert das Original und übergibt die Referenz an OCR.
    @Transactional
    public DocumentModel uploadDocument(DocumentModel document, byte[] content) {
        documentValidator.validate(document);
        document.setUploadedAt(Instant.now());
        document.setProcessingStatus("PROCESSING");
        DocumentModel saved = documentPersistence.save(document);
        log.debug("Document {} metadata saved in upload transaction; submitting for OCR", saved.getId());
        try {
            documentStorage.store(saved.getId().toString(), content, saved.getContentType());
            ocrPublisher.publish(saved);
        } catch (OcrPublishException ex) {
            throw new OcrSubmissionException(ex);
        }
        log.debug("Document {} submitted for OCR; upload transaction is ready to commit", saved.getId());
        return saved;
    }

    // Sucht die Dokumentdaten und meldet einen Fehler, wenn sie fehlen.
    public DocumentModel getDocument(UUID id) {
        return documentPersistence.findById(id).orElseThrow(() -> new DocumentNotFoundException(id));
    }
}
