ALTER TABLE ledger_entries
    ADD CONSTRAINT uk_ledger_entries_business_id_id UNIQUE (business_id, id);

ALTER TABLE ledger_entries
    DROP CONSTRAINT fk_ledger_entries_refund_of;

ALTER TABLE ledger_entries
    ADD CONSTRAINT fk_ledger_entries_business_refund_of
        FOREIGN KEY (business_id, refund_of)
        REFERENCES ledger_entries (business_id, id);

CREATE OR REPLACE FUNCTION enforce_refund_target_is_spend()
RETURNS trigger AS $$
DECLARE
    target_type VARCHAR(16);
BEGIN
    IF NEW.type = 'REFUND' THEN
        SELECT type INTO target_type
        FROM ledger_entries
        WHERE business_id = NEW.business_id
          AND id = NEW.refund_of;

        IF target_type IS NOT NULL AND target_type <> 'SPEND' THEN
            RAISE EXCEPTION 'Refund target % must be a SPEND entry belonging to business %',
                NEW.refund_of, NEW.business_id
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_enforce_refund_target_is_spend
    BEFORE INSERT OR UPDATE OF type, refund_of, business_id
    ON ledger_entries
    FOR EACH ROW
    EXECUTE FUNCTION enforce_refund_target_is_spend();
