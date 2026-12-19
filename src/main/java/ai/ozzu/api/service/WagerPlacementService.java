package ai.ozzu.api.service;

import ai.ozzu.api.persistence.entity.WagerEntity;
import ai.ozzu.api.persistence.enums.WagerStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;

@Service
public class WagerPlacementService {
    private final JdbcTemplate jdbc;

    public WagerPlacementService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    static int targetStake(WagerEntity wager) {
        return wager.getStatus() == WagerStatus.PLACED && "COMPLETE".equals(wager.getCustomizationStatus())
                ? wager.getStakeTokens() : 0;
    }

    /** Caller holds the event/wager locks and has flushed pending JPA writes. */
    @Transactional(propagation = Propagation.MANDATORY)
    public WagerStatus resolve(UUID eventId, UUID wagerId, UUID userId) {
        Boolean registered = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1
                    FROM wager_in_lounge wil
                    JOIN lounge_entries le
                      ON le.event_lounge_id = wil.event_lounge_id
                     AND le.user_id = ?
                     AND le.left_at IS NULL
                    JOIN event_lounges el
                      ON el.id = wil.event_lounge_id
                     AND el.event_id = wil.wager_event_id
                    WHERE wil.wager_event_id = ? AND wil.wager_id = ?
                )
                """, Boolean.class, userId, eventId, wagerId);
        return Boolean.TRUE.equals(registered) ? WagerStatus.PLACED : WagerStatus.CREATED;
    }
}
