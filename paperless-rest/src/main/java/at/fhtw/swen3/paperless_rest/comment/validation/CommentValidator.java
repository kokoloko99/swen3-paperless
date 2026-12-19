package at.fhtw.swen3.paperless_rest.comment.validation;

import at.fhtw.swen3.paperless_rest.comment.exception.InvalidCommentException;
import at.fhtw.swen3.paperless_rest.comment.models.CommentModel;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

// Prüft die Pflichtfelder und die erlaubte Textlänge eines Kommentars.
@Component
@Slf4j
public class CommentValidator {

    private static final int MAX_TEXT_LENGTH = 1000;

    // Prüft Dokument-ID, Autor und Text sowie die Grenze von 1000 Zeichen.
    public void validate(CommentModel comment) {
        if (comment == null) {
            reject("Comment must not be null");
        }
        if (comment.getDocumentId() == null) {
            reject("Comment document ID must not be null");
        }
        if (comment.getAuthor() == null || comment.getAuthor().isBlank()) {
            reject("Comment author must not be blank");
        }
        if (comment.getAuthor().length() > 255) {
            reject("Comment author must not exceed 255 characters");
        }
        if (comment.getText() == null || comment.getText().isBlank()) {
            reject("Comment text must not be blank");
        }
        if (comment.getText().length() > MAX_TEXT_LENGTH) {
            reject("Comment text must not exceed " + MAX_TEXT_LENGTH + " characters");
        }
    }

    // Protokolliert den Fehler und wirft eine InvalidCommentException.
    private void reject(String message) {
        log.warn("Comment validation failed: {}", message);
        throw new InvalidCommentException(message);
    }
}
