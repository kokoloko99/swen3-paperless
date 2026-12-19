package at.fhtw.swen3.paperless_rest.document.persistence.repository;

import at.fhtw.swen3.paperless_rest.document.persistence.entity.Document;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

// Spring Data stellt hier die Datenbankzugriffe für Dokumente bereit.
public interface DocumentRepository extends JpaRepository<Document, UUID> {
    // Atomic first-result-wins update: retries neither overwrite results nor recreate deleted documents.
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Document d set d.summary = :summary, d.processingStatus = 'COMPLETED', d.updatedAt = CURRENT_TIMESTAMP "
            + "where d.id = :id and d.summary is null")
    int storeSummaryIfAbsent(@Param("id") UUID id, @Param("summary") String summary);

    // A delayed failure must never overwrite a successfully stored summary.
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Document d set d.processingStatus = 'FAILED', d.updatedAt = CURRENT_TIMESTAMP "
            + "where d.id = :id and d.summary is null and d.processingStatus <> 'FAILED'")
    int markProcessingFailed(@Param("id") UUID id);

}
