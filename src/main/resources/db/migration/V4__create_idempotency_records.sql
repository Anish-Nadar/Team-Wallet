CREATE TABLE idempotency_records (
    id BIGSERIAL PRIMARY KEY,
    business_id VARCHAR(64) NOT NULL,
    idempotency_key VARCHAR(64) NOT NULL,
    endpoint VARCHAR(255) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    response_status INTEGER,
    response_body JSONB,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_idempotency_records_business FOREIGN KEY (business_id) REFERENCES businesses (id),
    CONSTRAINT uk_idempotency_records_business_key UNIQUE (business_id, idempotency_key)
);
