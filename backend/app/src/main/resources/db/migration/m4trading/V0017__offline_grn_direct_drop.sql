-- M4-12: offline GRN direct-drop and anomaly metadata on trading.doc_grn.
-- Keeps existing RLS policies and column UPDATE grants intact (V0001, V0010).
-- Allows offline direct-drop GRNs (doc 10 E-09, pending reconciliation decision) to persist
-- their reference metadata and anomaly flags alongside confirmed facts without rejecting till
-- uploads, while preserving the online invariant when no offline flags are recorded.
ALTER TABLE trading.doc_grn
    ADD COLUMN delivery_note_no text,
    ADD COLUMN supplier_ref text,
    ADD COLUMN offline_flags text[] NOT NULL DEFAULT '{}';

DO $$
DECLARE
    constraint_name text;
BEGIN
    SELECT c.conname
      INTO constraint_name
      FROM pg_constraint c
     WHERE c.conrelid = 'trading.doc_grn'::regclass
       AND c.contype = 'c'
       AND pg_get_constraintdef(c.oid) LIKE '%drop_id%supplier_id%';
    IF constraint_name IS NOT NULL THEN
        EXECUTE format('ALTER TABLE trading.doc_grn DROP CONSTRAINT %I', constraint_name);
    END IF;
END;
$$;

ALTER TABLE trading.doc_grn
    ADD CONSTRAINT doc_grn_source_check CHECK (
        ((drop_id IS NULL) <> (supplier_id IS NULL))
        OR (drop_id IS NULL AND supplier_id IS NULL AND array_length(offline_flags, 1) > 0)
    );
