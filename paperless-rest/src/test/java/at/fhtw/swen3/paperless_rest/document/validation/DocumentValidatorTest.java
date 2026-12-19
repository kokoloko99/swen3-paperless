package at.fhtw.swen3.paperless_rest.document.validation;

import at.fhtw.swen3.paperless_rest.document.exception.InvalidDocumentException;
import at.fhtw.swen3.paperless_rest.document.models.DocumentModel;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Prüft gültige und ungültige Dokumentangaben ohne Datenbank.
class DocumentValidatorTest {
    @Test void enforcesDatabaseFilenameLengthBoundary() {
        var document = validDocument();
        document.setFilename("a".repeat(251) + ".pdf");
        assertThatCode(() -> validator.validate(document)).doesNotThrowAnyException();
        document.setFilename("a".repeat(252) + ".pdf");
        assertThatThrownBy(() -> validator.validate(document)).isInstanceOf(InvalidDocumentException.class);
    }

    @Test void rejectsUnsupportedOrMismatchedFormats() {
        var text = validDocument();
        text.setFilename("test.txt");
        text.setContentType("text/plain");
        assertThatThrownBy(() -> validator.validate(text)).isInstanceOf(InvalidDocumentException.class);
        var mismatched = validDocument();
        mismatched.setFilename("test.exe");
        assertThatThrownBy(() -> validator.validate(mismatched)).isInstanceOf(InvalidDocumentException.class);
    }

    @Test void acceptsSupportedFormatsAndUppercaseExtensions() {
        for (String[] format : new String[][]{{"scan.PDF", "application/pdf"}, {"scan.PNG", "image/png"},
                {"scan.jpg", "image/jpeg"}, {"scan.jpeg", "image/jpeg"}, {"scan.tif", "image/tiff"}, {"scan.tiff", "image/tiff"}}) {
            var doc = validDocument();
            doc.setFilename(format[0]);
            doc.setContentType(format[1]);
            assertThatCode(() -> validator.validate(doc)).doesNotThrowAnyException();
        }
    }

    private final DocumentValidator validator = new DocumentValidator();

    private DocumentModel validDocument() {
        DocumentModel document = new DocumentModel();
        document.setFilename("paper.pdf");
        document.setContentType("application/pdf");
        document.setSize(1L);
        return document;
    }

    // Prüft, dass gültige Angaben akzeptiert werden.
    @Test
    void acceptsValidDocument() {
        assertThatCode(() -> validator.validate(validDocument())).doesNotThrowAnyException();
    }

    // Prüft, dass ein fehlendes Dokumentobjekt abgelehnt wird.
    @Test
    void rejectsNullDocument() {
        assertThatThrownBy(() -> validator.validate(null)).isInstanceOf(InvalidDocumentException.class);
    }

    // Prüft, dass ein fehlender oder leerer Dateiname abgelehnt wird.
    @Test
    void rejectsMissingOrBlankFilename() {
        DocumentModel missingFilename = validDocument();
        missingFilename.setFilename(null);
        assertThatThrownBy(() -> validator.validate(missingFilename)).isInstanceOf(InvalidDocumentException.class);

        DocumentModel blankFilename = validDocument();
        blankFilename.setFilename(" ");
        assertThatThrownBy(() -> validator.validate(blankFilename)).isInstanceOf(InvalidDocumentException.class);
    }

    // Prüft, dass ein fehlender oder leerer Dateityp abgelehnt wird.
    @Test
    void rejectsMissingOrBlankContentType() {
        DocumentModel missingType = validDocument();
        missingType.setContentType(null);
        assertThatThrownBy(() -> validator.validate(missingType)).isInstanceOf(InvalidDocumentException.class);

        DocumentModel blankType = validDocument();
        blankType.setContentType(" ");
        assertThatThrownBy(() -> validator.validate(blankType)).isInstanceOf(InvalidDocumentException.class);
    }

    // Prüft, dass leere Dateien und negative Größen abgelehnt werden.
    @Test
    void rejectsZeroOrNegativeFileSize() {
        DocumentModel empty = validDocument();
        empty.setSize(0L);
        assertThatThrownBy(() -> validator.validate(empty)).isInstanceOf(InvalidDocumentException.class);

        DocumentModel negative = validDocument();
        negative.setSize(-1L);
        assertThatThrownBy(() -> validator.validate(negative)).isInstanceOf(InvalidDocumentException.class);
    }
}
