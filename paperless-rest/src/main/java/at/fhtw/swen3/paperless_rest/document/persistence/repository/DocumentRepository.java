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

    // Out-of-order OCR events must not move a document back from the GenAI stage.
    // Any delayed event after a stored summary is ignored.
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Document d set d.processingStatus = :status, d.updatedAt = CURRENT_TIMESTAMP "
            + "where d.id = :id and d.summary is null and d.processingStatus <> :status and ("
            + ":status in ('SUMMARIZING', 'SUMMARY_FAILED') or "
            + "(:status = 'SUMMARY_PENDING' and d.processingStatus in ('UNKNOWN', 'OCR_PENDING', 'OCR_PROCESSING', 'OCR_FAILED')) or "
            + "(:status in ('OCR_PROCESSING', 'OCR_FAILED') and d.processingStatus in "
            + "('UNKNOWN', 'OCR_PENDING', 'OCR_PROCESSING', 'OCR_FAILED')))")
    int storeProcessingStatus(@Param("id") UUID id, @Param("status") String status);
}
