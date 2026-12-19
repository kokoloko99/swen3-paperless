package at.fhtw.swen3.paperless_rest.document.persistence.entity;

import at.fhtw.swen3.paperless_rest.common.persistence.entity.AuditableEntity;
import jakarta.persistence.Entity;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

// Beschreibt die Dokumentmetadaten in der Datenbank und speichert keinen Dateiinhalt.
@Entity
@Getter
@Setter
@NoArgsConstructor
public class Document extends AuditableEntity {

    private String filename;

    private String contentType;

    private long size;

    private Instant uploadedAt;

    @jakarta.persistence.Column(columnDefinition = "text")
    private String summary;

    @jakarta.persistence.Column(nullable = false, length = 32)
    private String processingStatus = "PROCESSING";
}
