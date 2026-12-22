-- Strengthen refund target integrity without modifying V1-V7.
-- 1. Lock the referenced target row FOR SHARE when inserting/updating a REFUND so a
--    concurrent UPDATE of the target's type cannot race past the check.
CREATE OR REPLACE FUNCTION enforce_refund_target_is_spend()
RETURNS trigger AS $$
DECLARE
    target_type VARCHAR(16);
BEGIN
    IF NEW.type = 'REFUND' THEN
        SELECT type INTO target_type
        FROM ledger_entries
        WHERE business_id = NEW.business_id
          AND id = NEW.refund_of
        FOR SHARE;

        IF target_type IS NOT NULL AND target_type <> 'SPEND' THEN
            RAISE EXCEPTION 'Refund target % must be a SPEND entry belonging to business %',
                NEW.refund_of, NEW.business_id
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- 2. Prevent changing the type of a SPEND row while any REFUND references it.
--    (Deleting a referenced SPEND or altering its id/business_id is already blocked
--    by fk_ledger_entries_business_refund_of with default NO ACTION.)
CREATE OR REPLACE FUNCTION prevent_referenced_spend_type_change()
RETURNS trigger AS $$
BEGIN
    IF OLD.type = 'SPEND' AND NEW.type <> 'SPEND' THEN
        IF EXISTS (
            SELECT 1
            FROM ledger_entries
            WHERE business_id = OLD.business_id
              AND refund_of = OLD.id
        ) THEN
            RAISE EXCEPTION 'Cannot change type of SPEND entry % while refunds reference it', OLD.id
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_prevent_referenced_spend_type_change
    BEFORE UPDATE OF type
    ON ledger_entries
    FOR EACH ROW
    EXECUTE FUNCTION prevent_referenced_spend_type_change();
