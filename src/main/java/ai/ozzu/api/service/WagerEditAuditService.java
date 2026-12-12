package ai.ozzu.api.service;

import ai.ozzu.api.persistence.entity.WagerEntity;
import ai.ozzu.api.persistence.enums.WagerStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class WagerEditAuditService {
    private final JdbcTemplate jdbc;

    public WagerEditAuditService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public String snapshot(UUID eventId, UUID wagerId) {
        return jdbc.queryForObject("""
                SELECT jsonb_build_object(
                    'wager', to_jsonb(w),
                    'cards', COALESCE((
                        SELECT jsonb_agg(to_jsonb(c) ORDER BY c.id)
                        FROM wager_cards c
                        WHERE c.wager_event_id = w.event_id AND c.wager_id = w.id
                    ), '[]'::jsonb),
                    'bindings', COALESCE((
                        SELECT jsonb_agg(to_jsonb(b) ORDER BY b.id)
                        FROM wager_card_bindings b JOIN wager_cards c ON c.id = b.wager_card_id
                        WHERE c.wager_event_id = w.event_id AND c.wager_id = w.id
                    ), '[]'::jsonb)
                )::text
                FROM wagers w WHERE w.event_id = ? AND w.id = ?
                """, String.class, eventId, wagerId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(UUID actorUserId, WagerEntity wager, WagerStatus previousStatus,
                       String beforeSnapshot, String reason, UUID replacementOf) {
        String afterSnapshot = snapshot(wager.getEventId(), wager.getId());
        jdbc.update("""
                INSERT INTO wager_state_events (
                    id, wager_event_id, wager_id, user_id, request_id,
                    old_status, new_status, reason, metadata, created_at, event_id
                ) VALUES (?, ?, ?, ?, ?, CAST(? AS wager_status), CAST(? AS wager_status), ?,
                    jsonb_build_object(
                        'before', CAST(? AS jsonb), 'after', CAST(? AS jsonb),
                        'replacesWagerId', CAST(? AS text), 'source', 'wager_edit_service'
                    ), now(), ?)
                """, UUID.randomUUID(), wager.getEventId(), wager.getId(), actorUserId, UUID.randomUUID(),
                previousStatus == null ? null : previousStatus.name(), wager.getStatus().name(), reason,
                beforeSnapshot, afterSnapshot, replacementOf == null ? null : replacementOf.toString(),
                wager.getEventId());
    }
}
