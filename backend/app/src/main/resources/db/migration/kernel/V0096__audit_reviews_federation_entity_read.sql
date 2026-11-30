-- Allow Federation users in OWN scope (where scope_entity = system_entity)
-- to read reviews across all entities, matching FEDERATION_VIEW.

GRANT EXECUTE ON FUNCTION kernel.system_entity() TO kernel_audit_reader;
GRANT SELECT ON kernel.system_identity TO kernel_audit_reader;

DROP POLICY IF EXISTS audit_reader_system_identity ON kernel.system_identity;
CREATE POLICY audit_reader_system_identity ON kernel.system_identity
    FOR SELECT TO kernel_audit_reader USING (true);

DROP POLICY IF EXISTS audit_review_read ON kernel.audit_event;
CREATE POLICY audit_review_read ON kernel.audit_event FOR SELECT TO kernel_audit_reader
    USING (kernel.scope_class() = 'FEDERATION_VIEW'
           OR (kernel.scope_class() = 'OWN'
               AND (owner_entity_id = kernel.scope_entity()
                    OR kernel.scope_entity() = (SELECT kernel.system_entity()))));

GRANT CREATE ON SCHEMA kernel TO kernel_audit_reader;
SET ROLE kernel_audit_reader;

CREATE OR REPLACE FUNCTION kernel.list_audit_reviews(
    p_event_types text[],
    p_limit integer DEFAULT 100
)
RETURNS TABLE (
    audit_id uuid,
    event_type_code text,
    occurred_at timestamptz,
    owner_entity_id uuid,
    subject_id uuid,
    after_state text
)
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog, kernel, pg_temp
AS $$
BEGIN
    IF kernel.scope_class() IS DISTINCT FROM 'OWN' AND kernel.scope_class() IS DISTINCT FROM 'FEDERATION_VIEW' THEN
        RAISE EXCEPTION 'list_audit_reviews requires OWN or FEDERATION_VIEW scope'
            USING ERRCODE = 'insufficient_privilege';
    END IF;

    RETURN QUERY
    SELECT a.audit_id,
           a.event_type_code::text,
           a.occurred_at,
           a.owner_entity_id,
           a.subject_id,
           a.after_state::text
      FROM kernel.audit_event a
      JOIN kernel.audit_event_type t ON t.event_type_code = a.event_type_code
     WHERE t.severity = 'REVIEW'
       AND a.event_type_code = ANY (coalesce(p_event_types, '{}'::text[]))
       AND (kernel.scope_class() = 'FEDERATION_VIEW'
            OR kernel.scope_entity() = (SELECT kernel.system_entity())
            OR a.owner_entity_id = kernel.scope_entity())
       AND (kernel.scope_location() IS NULL OR a.location_id IS NULL OR a.location_id = kernel.scope_location())
     ORDER BY a.occurred_at DESC
     LIMIT greatest(1, least(coalesce(p_limit, 100), 1000));
END;
$$;

CREATE OR REPLACE FUNCTION kernel.audit_review_exists(
    p_event_type text,
    p_subject_id uuid,
    p_detail_key text DEFAULT NULL,
    p_detail_value text DEFAULT NULL
)
RETURNS boolean
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog, kernel, pg_temp
AS $$
BEGIN
    IF kernel.scope_class() IS DISTINCT FROM 'OWN' AND kernel.scope_class() IS DISTINCT FROM 'FEDERATION_VIEW' THEN
        RAISE EXCEPTION 'audit_review_exists requires OWN or FEDERATION_VIEW scope'
            USING ERRCODE = 'insufficient_privilege';
    END IF;

    RETURN EXISTS (
        SELECT 1
          FROM kernel.audit_event a
          JOIN kernel.audit_event_type t ON t.event_type_code = a.event_type_code
         WHERE t.severity = 'REVIEW'
           AND a.event_type_code = p_event_type
           AND (kernel.scope_class() = 'FEDERATION_VIEW'
                OR kernel.scope_entity() = (SELECT kernel.system_entity())
                OR a.owner_entity_id = kernel.scope_entity())
           AND (kernel.scope_location() IS NULL OR a.location_id IS NULL OR a.location_id = kernel.scope_location())
           AND a.subject_id = p_subject_id
           AND (p_detail_key IS NULL OR a.after_state ->> p_detail_key = p_detail_value)
    );
END;
$$;

RESET ROLE;
REVOKE CREATE ON SCHEMA kernel FROM kernel_audit_reader;
