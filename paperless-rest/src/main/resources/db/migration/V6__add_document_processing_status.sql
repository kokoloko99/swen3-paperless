ALTER TABLE document ADD COLUMN processing_status VARCHAR(32) NOT NULL DEFAULT 'UNKNOWN';
UPDATE document SET processing_status = 'COMPLETED' WHERE summary IS NOT NULL;
