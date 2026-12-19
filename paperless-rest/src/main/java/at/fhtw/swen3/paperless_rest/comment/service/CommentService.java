package at.fhtw.swen3.paperless_rest.comment.service;

import at.fhtw.swen3.paperless_rest.comment.models.CommentModel;
import at.fhtw.swen3.paperless_rest.document.exception.DocumentNotFoundException;
import at.fhtw.swen3.paperless_rest.comment.persistence.CommentPersistence;
import at.fhtw.swen3.paperless_rest.comment.validation.CommentValidator;
import at.fhtw.swen3.paperless_rest.document.persistence.DocumentPersistence;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

// Steuert das Hinzufügen, Lesen und Löschen von Kommentaren.
@Service
@RequiredArgsConstructor
@Slf4j
public class CommentService {

    private final CommentPersistence commentPersistence;
    private final DocumentPersistence documentPersistence;
    private final CommentValidator commentValidator;

    // Prüft die Daten und das Dokument, setzt den Zeitstempel und speichert den Kommentar.
    public CommentModel addComment(CommentModel comment) {
        commentValidator.validate(comment);

        requireDocument(comment.getDocumentId());

        comment.setCreatedAt(Instant.now());

        CommentModel saved = commentPersistence.save(comment);
        log.info("Created comment {} for document {}", saved.getId(), saved.getDocumentId());
        return saved;
    }

    // Prüft das Dokument und lädt dann seine Kommentare.
    public List<CommentModel> getComments(UUID documentId) {
        requireDocument(documentId);

        List<CommentModel> comments = commentPersistence.findByDocumentId(documentId);
        log.debug("Found {} comments for document {}", comments.size(), documentId);
        return comments;
    }

    // Löscht den Kommentar nur, wenn er zum angegebenen Dokument gehört.
    public void deleteComment(UUID documentId, UUID commentId) {
        commentPersistence.findById(commentId)
                .filter(comment -> documentId.equals(comment.getDocumentId()))
                .ifPresent(comment -> {
                    commentPersistence.deleteById(commentId);
                    log.info("Deleted comment {} from document {}", commentId, documentId);
                });
    }

    private void requireDocument(UUID id) {
        if (!documentPersistence.existsById(id)) throw new DocumentNotFoundException(id);
    }
}
