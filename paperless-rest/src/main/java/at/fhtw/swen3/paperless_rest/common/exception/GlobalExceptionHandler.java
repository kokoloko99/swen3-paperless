package at.fhtw.swen3.paperless_rest.common.exception;

import at.fhtw.swen3.paperless_rest.document.exception.DocumentNotFoundException;
import at.fhtw.swen3.paperless_rest.document.exception.InvalidDocumentException;
import at.fhtw.swen3.paperless_rest.comment.exception.InvalidCommentException;
import at.fhtw.swen3.paperless_rest.common.persistence.PersistenceOperationException;
import at.fhtw.swen3.paperless_rest.document.exception.OcrSubmissionException;
import at.fhtw.swen3.paperless_rest.document.controller.DocumentReadException;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import lombok.RequiredArgsConstructor;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

// Übersetzt Fehler zentral in passende HTTP-Antworten.
@RestControllerAdvice
@RequiredArgsConstructor
@Slf4j
public class GlobalExceptionHandler {


    // Gibt bei einem fehlgeschlagenen OCR-Versand Status 503 zurück.
    @ExceptionHandler(OcrSubmissionException.class)
    public ResponseEntity<String> handleOcrSubmission(OcrSubmissionException ex) {
        log.error("OCR submission failed", ex);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body("OCR service unavailable. Please try again later.");
    }

    // Auch der Start oder Abschluss einer Transaktion kann außerhalb des Adapters fehlschlagen.
    // Protokolliert Datenbankfehler und antwortet mit Status 503.
    @ExceptionHandler({PersistenceOperationException.class, DataAccessException.class, TransactionException.class,
            at.fhtw.swen3.paperless_rest.document.storage.DocumentStorageException.class,
            at.fhtw.swen3.paperless_rest.document.service.DocumentSearchException.class})
    public ResponseEntity<String> handlePersistence(Exception ex) {
        log.error("Document backend operation failed", ex);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body("Document storage unavailable. Please try again later.");
    }

    // Meldet einen Fehler beim Lesen der Upload-Datei mit Status 500.
    @ExceptionHandler(DocumentReadException.class)
    public ResponseEntity<String> handleDocumentRead(DocumentReadException ex) {
        log.error("Uploaded file could not be read", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body("Could not read the uploaded file.");
    }

    // Lehnt eine zu große Datei mit Status 413 ab.
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<String> handleUploadTooLarge(MaxUploadSizeExceededException ex) {
        log.warn("Upload exceeded the configured size limit");
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                .body("Uploaded file exceeds the allowed size.");
    }

    // Meldet ein fehlendes Dokument mit Status 404.
    @ExceptionHandler(DocumentNotFoundException.class)
    public ResponseEntity<String> handleDocumentNotFound(DocumentNotFoundException ex) {
        log.warn("Document request failed: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ex.getMessage());
    }

    @ExceptionHandler({InvalidCommentException.class, InvalidDocumentException.class})
    public ResponseEntity<String> handleValidation(RuntimeException ex) {
        log.warn("Request failed validation: {}", ex.getMessage());
        return ResponseEntity.badRequest().body(ex.getMessage());
    }

    @ExceptionHandler({
            MethodArgumentTypeMismatchException.class,
            MissingServletRequestPartException.class,
            MissingServletRequestParameterException.class,
            HttpMessageNotReadableException.class
    })
    // Meldet falsch aufgebaute Anfragen mit Status 400.
    public ResponseEntity<String> handleBadRequest(Exception ex) {
        log.warn("Request was invalid: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("Invalid request");
    }

    // Meldet eine nicht gefundene Ressource mit Status 404.
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<String> handleNoResource(NoResourceFoundException ex) {
        log.debug("Resource was not found: {}", ex.getResourcePath());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body("Not found");
    }

    // Protokolliert unerwartete Fehler und liefert eine allgemeine Meldung mit Status 500.
    @ExceptionHandler(Exception.class)
    public ResponseEntity<String> handleUnexpected(Exception ex) {
        log.error("Unexpected request failure", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Internal server error");
    }
}
