package at.fhtw.swen3.paperless_rest.document.validation;

import at.fhtw.swen3.paperless_rest.document.exception.InvalidDocumentException;
import at.fhtw.swen3.paperless_rest.document.models.DocumentModel;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

// Prüft die Pflichtangaben eines hochgeladenen Dokuments.
@Component
@Slf4j
public class DocumentValidator {

    private static final java.util.Map<String, java.util.Set<String>> SUPPORTED_FORMATS = java.util.Map.of(
            "application/pdf", java.util.Set.of("pdf"),
            "image/png", java.util.Set.of("png"),
            "image/jpeg", java.util.Set.of("jpg", "jpeg"),
            "image/tiff", java.util.Set.of("tif", "tiff"));


    // Prüft, ob Dateiname und Dateityp vorhanden sind und die Datei nicht leer ist.
    public void validate(DocumentModel document) {
        if (document == null) {
            reject("Document must not be null");
        }
        if (document.getFilename() == null || document.getFilename().isBlank()) {
            reject("Document filename must not be blank");
        }
        if (document.getFilename().length() > 255) {
            reject("Document filename must not exceed 255 characters");
        }
        if (document.getContentType() == null || document.getContentType().isBlank()) {
            reject("Document content type must not be blank");
        }
        if (document.getSize() <= 0) {
            reject("Document size must be greater than zero");
        }
        String filename = document.getFilename();
        String extension = filename.substring(filename.lastIndexOf('.') + 1).toLowerCase(java.util.Locale.ROOT);
        var extensions = SUPPORTED_FORMATS.get(document.getContentType());
        if (extensions == null || !extensions.contains(extension)) {
            reject("Supported document formats are PDF, PNG, JPEG and TIFF");
        }
    }

    // Protokolliert die ungültige Angabe und wirft eine InvalidDocumentException.
    private void reject(String message) {
        log.warn("Document validation failed: {}", message);
        throw new InvalidDocumentException(message);
    }
}
