-- Run once after deploying registration-based placement, during a quiet period.
-- Only scheduled events are editable. Leave historical results for separate review.
BEGIN;
SET LOCAL lock_timeout = '5s';

-- Follow application lock order. Recheck registrations after taking event locks.
CREATE TEMP TABLE placement_events ON COMMIT DROP AS
    SELECT e.id FROM events e
    WHERE e.status = 'SCHEDULED'
      AND EXISTS (SELECT 1 FROM wagers w WHERE w.event_id = e.id
                  AND NOT w.is_deleted AND w.status = 'PLACED')
    ORDER BY e.id FOR UPDATE;

CREATE TEMP TABLE placement_repairs ON COMMIT DROP AS
SELECT w.event_id, w.id, w.user_id, w.domain_id
FROM wagers w JOIN placement_events e ON e.id = w.event_id
WHERE NOT w.is_deleted AND w.status = 'PLACED'
  AND NOT EXISTS (
      SELECT 1 FROM wager_in_lounge wil
      JOIN lounge_entries le ON le.event_lounge_id = wil.event_lounge_id
          AND le.user_id = w.user_id AND le.left_at IS NULL
      JOIN event_lounges el ON el.id = wil.event_lounge_id AND el.event_id = w.event_id
      WHERE wil.wager_event_id = w.event_id AND wil.wager_id = w.id
  )
FOR UPDATE OF w;

DO $$
BEGIN
    PERFORM u.id FROM users u WHERE u.id IN (SELECT user_id FROM placement_repairs)
    ORDER BY u.id FOR UPDATE;
END $$;

-- Refund the outstanding balance, including any previous edits and partial refunds.
INSERT INTO token_ledger (id, user_id, domain_id, event_id, wager_event_id, wager_id,
                          txn_type, amount, reason, idempotency_key)
SELECT gen_random_uuid(), r.user_id, r.domain_id, r.event_id, r.event_id, r.id,
       'WAGER_REFUND_CREDIT', -sum(t.amount), 'Unregistered wager placement correction',
       'PLACEMENT_REPAIR:' || r.event_id || ':' || r.id
FROM placement_repairs r JOIN token_ledger t
  ON t.wager_event_id = r.event_id AND t.wager_id = r.id AND t.user_id = r.user_id
WHERE t.txn_type IN ('WAGER_STAKE_DEBIT', 'WAGER_REFUND_CREDIT')
GROUP BY r.event_id, r.id, r.user_id, r.domain_id
HAVING sum(t.amount) < 0;

UPDATE wagers w SET status = 'CREATED', updated_at = now()
FROM placement_repairs r WHERE w.event_id = r.event_id AND w.id = r.id;

INSERT INTO wager_state_events (id, wager_event_id, wager_id, user_id, request_id,
                                old_status, new_status, reason, event_id)
SELECT gen_random_uuid(), event_id, id, user_id, gen_random_uuid(),
       'PLACED', 'CREATED', 'unregistered_wager_repair', event_id
FROM placement_repairs;
COMMIT;
