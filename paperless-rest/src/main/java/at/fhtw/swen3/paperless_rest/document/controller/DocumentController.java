package at.fhtw.swen3.paperless_rest.document.controller;

import at.fhtw.swen3.paperless_rest.document.models.DocumentModel;
import at.fhtw.swen3.paperless_rest.document.dto.DocumentDto;
import at.fhtw.swen3.paperless_rest.document.mapper.DocumentDtoMapper;
import at.fhtw.swen3.paperless_rest.document.service.DocumentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;
import java.io.IOException;

// Nimmt Anfragen zum Hochladen und Lesen von Dokumentdaten entgegen.
@RestController
@RequestMapping("/api/v1/documents")
@RequiredArgsConstructor
@Slf4j
public class DocumentController {

    private final DocumentService documentService;
    private final at.fhtw.swen3.paperless_rest.document.service.DocumentSearchService documentSearchService;
    private final DocumentDtoMapper documentDtoMapper;

    @GetMapping
    public java.util.List<DocumentDto> search(@RequestParam String query) {
        return documentSearchService.search(query).stream().map(documentDtoMapper::toDto).toList();
    }

    // Löscht das Dokument samt Kommentaren und antwortet mit Status 204.
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        documentService.deleteDocument(id);
        log.info("Document {} and its comments deleted", id);
        return ResponseEntity.noContent().build();
    }

    // Liest die Datei, übergibt sie dem Service und antwortet bei Erfolg mit Status 201.
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<DocumentDto> upload(@RequestParam("file") MultipartFile file) {
        log.info("Document upload received: {} ({} bytes, type {})",
                file.getOriginalFilename(), file.getSize(), file.getContentType());
        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException ex) {
            throw new DocumentReadException(ex);
        }
        DocumentModel saved = documentService.uploadDocument(documentDtoMapper.toModel(file), content);
        // Die Datenbanktransaktion ist nach der Rückkehr aus dem Service abgeschlossen.
        log.info("Document upload completed: document {} ({}) stored and submitted for OCR",
                saved.getId(), saved.getFilename());
        return ResponseEntity.status(HttpStatus.CREATED).body(documentDtoMapper.toDto(saved));
    }

    // Lädt die Metadaten eines Dokuments und antwortet mit Status 200.
    @GetMapping("/{id}")
    public ResponseEntity<DocumentDto> get(@PathVariable UUID id) {
        log.debug("Getting document {}", id);
        return ResponseEntity.ok(documentDtoMapper.toDto(documentService.getDocument(id)));
    }
}
