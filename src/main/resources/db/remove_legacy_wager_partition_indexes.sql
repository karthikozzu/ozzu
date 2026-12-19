-- Run as the table owner during a quiet window after installing
-- uq_wagers_current_user_event. Locks include all wager partitions.
BEGIN;
SET LOCAL lock_timeout = '5s';
SET LOCAL search_path = public, pg_catalog;
LOCK TABLE public.wagers IN ACCESS EXCLUSIVE MODE;

DO $migration$
DECLARE
    leaf record;
    legacy regclass;
    removed integer := 0;
BEGIN
    -- Never remove the legacy rule unless the replacement is valid and complete.
    IF NOT EXISTS (
        SELECT FROM pg_index i
        WHERE i.indexrelid = 'public.uq_wagers_current_user_event'::regclass
          AND i.indrelid = 'public.wagers'::regclass
          AND i.indisunique AND i.indisvalid AND i.indisready
          AND i.indnkeyatts = 2
          AND pg_get_indexdef(i.indexrelid, 1, true) = 'event_id'
          AND pg_get_indexdef(i.indexrelid, 2, true) = 'user_id'
          AND pg_get_expr(i.indpred, i.indrelid) =
              '((is_deleted = false) AND (status <> ''CANCELED''::wager_status))'
    ) THEN
        RAISE EXCEPTION 'Unexpected current wager index definition';
    END IF;

    FOR leaf IN
        SELECT t.relid, c.relname, n.nspname
        FROM pg_partition_tree('public.wagers') t
        JOIN pg_class c ON c.oid = t.relid
        JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE t.isleaf
    LOOP
        IF NOT EXISTS (
            SELECT FROM pg_partition_tree('public.uq_wagers_current_user_event') p
            JOIN pg_index i ON i.indexrelid = p.relid
            WHERE i.indrelid = leaf.relid AND i.indisvalid AND i.indisready AND i.indisunique
        ) THEN
            RAISE EXCEPTION 'Missing current index on %', leaf.relid;
        END IF;

        legacy := to_regclass(format('%I.%I', leaf.nspname, 'ux_' || leaf.relname || '_active_user_event'));
        IF legacy IS NULL THEN
            CONTINUE;
        END IF;
        IF NOT EXISTS (
            SELECT FROM pg_index i
            WHERE i.indexrelid = legacy AND i.indrelid = leaf.relid
              AND i.indisunique AND i.indnatts = 2
              AND pg_get_indexdef(i.indexrelid, 1, true) = 'event_id'
              AND pg_get_indexdef(i.indexrelid, 2, true) = 'user_id'
              AND pg_get_expr(i.indpred, i.indrelid) = '(is_deleted = false)'
              AND NOT EXISTS (SELECT FROM pg_inherits WHERE inhrelid = legacy)
              AND NOT EXISTS (SELECT FROM pg_constraint WHERE conindid = legacy)
        ) THEN
            RAISE EXCEPTION 'Unexpected legacy index definition on %', leaf.relid;
        END IF;
        EXECUTE format('DROP INDEX %s RESTRICT', legacy);
        removed := removed + 1;
    END LOOP;
    RAISE NOTICE 'Removed % standalone legacy wager indexes', removed;
END
$migration$;
COMMIT;
