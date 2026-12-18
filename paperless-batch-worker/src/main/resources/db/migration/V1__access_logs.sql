CREATE TABLE batch.access_log (
    id BIGSERIAL PRIMARY KEY,
    source_system VARCHAR(100) NOT NULL,
    document_id UUID NOT NULL,
    accessed_at TIMESTAMPTZ NOT NULL,
    action VARCHAR(8) NOT NULL CHECK (action IN ('VIEW', 'DOWNLOAD'))
);
