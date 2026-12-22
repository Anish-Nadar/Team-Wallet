CREATE TABLE ledger_day_checkpoints (
    business_id VARCHAR(64) NOT NULL,
    day VARCHAR(10) NOT NULL,
    entry_count INTEGER NOT NULL,
    last_entry_id VARCHAR(64) NOT NULL,
    last_digest CHAR(64) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT pk_ledger_day_checkpoints PRIMARY KEY (business_id, day),
    CONSTRAINT fk_ledger_day_checkpoints_business FOREIGN KEY (business_id) REFERENCES businesses (id),
    CONSTRAINT chk_ledger_day_checkpoints_day_format CHECK (day ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$'),
    CONSTRAINT chk_ledger_day_checkpoints_entry_count_positive CHECK (entry_count >= 1),
    CONSTRAINT chk_ledger_day_checkpoints_last_digest_hex CHECK (last_digest ~ '^[0-9a-f]{64}$')
);

-- Deterministically backfill existing (business_id, day) chains without modifying historical entries.
INSERT INTO ledger_day_checkpoints (business_id, day, entry_count, last_entry_id, last_digest, updated_at)
SELECT DISTINCT ON (business_id, day)
    business_id,
    day,
    seq,
    id,
    digest,
    created_at
FROM ledger_entries
ORDER BY business_id, day, seq DESC;
