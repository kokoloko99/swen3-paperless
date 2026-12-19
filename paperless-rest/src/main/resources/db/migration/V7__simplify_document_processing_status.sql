UPDATE document SET processing_status = CASE
    WHEN summary IS NOT NULL THEN 'COMPLETED'
    WHEN processing_status IN ('OCR_FAILED', 'SUMMARY_FAILED', 'FAILED') THEN 'FAILED'
    ELSE 'PROCESSING'
END;
ALTER TABLE document ALTER COLUMN processing_status SET DEFAULT 'PROCESSING';
