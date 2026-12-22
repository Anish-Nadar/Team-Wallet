ALTER TABLE ledger_entries
    ADD COLUMN refund_of VARCHAR(64);

ALTER TABLE ledger_entries
    ADD CONSTRAINT fk_ledger_entries_refund_of
        FOREIGN KEY (refund_of) REFERENCES ledger_entries (id);

ALTER TABLE ledger_entries
    DROP CONSTRAINT chk_ledger_entries_type;

ALTER TABLE ledger_entries
    ADD CONSTRAINT chk_ledger_entries_type
        CHECK (type IN ('TOPUP', 'SPEND', 'REFUND'));

ALTER TABLE ledger_entries
    ADD CONSTRAINT chk_ledger_entries_refund_of_consistency
        CHECK (
            (type = 'REFUND' AND refund_of IS NOT NULL)
            OR (type IN ('TOPUP', 'SPEND') AND refund_of IS NULL)
        );

ALTER TABLE ledger_entries
    ADD CONSTRAINT chk_ledger_entries_no_self_refund
        CHECK (refund_of IS NULL OR refund_of <> id);

CREATE INDEX idx_ledger_entries_refund_of
    ON ledger_entries (refund_of)
    WHERE refund_of IS NOT NULL;
