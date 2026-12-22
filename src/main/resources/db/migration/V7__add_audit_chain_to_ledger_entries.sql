ALTER TABLE ledger_entries
    ADD COLUMN day VARCHAR(10),
    ADD COLUMN seq INTEGER,
    ADD COLUMN previous_digest CHAR(64),
    ADD COLUMN digest CHAR(64);

-- Backfill any pre-existing historical rows deterministically using IST day,
-- sequential numbering per (business_id, day), and exact PDF section 4 SHA-256 chain.
DO $$
DECLARE
    biz_day RECORD;
    entry RECORD;
    current_seq INTEGER;
    prev_digest CHAR(64);
    created_text TEXT;
    computed_digest CHAR(64);
BEGIN
    FOR biz_day IN
        SELECT DISTINCT
            business_id,
            to_char(created_at AT TIME ZONE 'Asia/Kolkata', 'YYYY-MM-DD') AS entry_day
        FROM ledger_entries
        WHERE day IS NULL
        ORDER BY business_id, entry_day
    LOOP
        current_seq := 0;
        prev_digest := encode(
            sha256(convert_to('genesis' || E'\n' || biz_day.business_id || E'\n' || biz_day.entry_day, 'UTF8')),
            'hex'
        );

        FOR entry IN
            SELECT id, type, amount, date_trunc('milliseconds', created_at) AS created_ms
            FROM ledger_entries
            WHERE business_id = biz_day.business_id
              AND to_char(created_at AT TIME ZONE 'Asia/Kolkata', 'YYYY-MM-DD') = biz_day.entry_day
              AND day IS NULL
            ORDER BY created_at ASC, id ASC
        LOOP
            current_seq := current_seq + 1;
            created_text := to_char(entry.created_ms AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"');
            computed_digest := encode(
                sha256(convert_to(
                    prev_digest || E'\n' || entry.id || E'\n' || entry.type || E'\n'
                    || entry.amount::TEXT || E'\n' || created_text || E'\n' || biz_day.business_id,
                    'UTF8'
                )),
                'hex'
            );

            UPDATE ledger_entries
            SET created_at = entry.created_ms,
                day = biz_day.entry_day,
                seq = current_seq,
                previous_digest = prev_digest,
                digest = computed_digest
            WHERE id = entry.id;

            prev_digest := computed_digest;
        END LOOP;
    END LOOP;
END $$;

ALTER TABLE ledger_entries
    ALTER COLUMN day SET NOT NULL,
    ALTER COLUMN seq SET NOT NULL,
    ALTER COLUMN previous_digest SET NOT NULL,
    ALTER COLUMN digest SET NOT NULL;

ALTER TABLE ledger_entries
    ADD CONSTRAINT chk_ledger_entries_day_format CHECK (day ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$'),
    ADD CONSTRAINT chk_ledger_entries_seq_positive CHECK (seq >= 1),
    ADD CONSTRAINT chk_ledger_entries_previous_digest_hex CHECK (previous_digest ~ '^[0-9a-f]{64}$'),
    ADD CONSTRAINT chk_ledger_entries_digest_hex CHECK (digest ~ '^[0-9a-f]{64}$'),
    ADD CONSTRAINT uk_ledger_entries_business_day_seq UNIQUE (business_id, day, seq),
    ADD CONSTRAINT uk_ledger_entries_business_day_prev_digest UNIQUE (business_id, day, previous_digest);
