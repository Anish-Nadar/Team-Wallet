CREATE TABLE ledger_entries (
    id VARCHAR(64) PRIMARY KEY,
    business_id VARCHAR(64) NOT NULL,
    type VARCHAR(16) NOT NULL,
    amount BIGINT NOT NULL,
    memo VARCHAR(140),
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_ledger_entries_business FOREIGN KEY (business_id) REFERENCES businesses (id),
    CONSTRAINT chk_ledger_entries_type CHECK (type IN ('TOPUP', 'SPEND')),
    CONSTRAINT chk_ledger_entries_amount_range CHECK (amount >= 1 AND amount <= 10000000)
);

CREATE INDEX idx_ledger_entries_business_id ON ledger_entries (business_id);
