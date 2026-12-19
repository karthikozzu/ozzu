package ai.ozzu.api.service;

import ai.ozzu.api.persistence.entity.EventEntity;
import ai.ozzu.api.persistence.entity.WagerEntity;
import ai.ozzu.api.persistence.enums.EventStatus;
import ai.ozzu.api.persistence.enums.WagerStatus;
import ai.ozzu.api.persistence.repo.EventRepository;
import ai.ozzu.api.persistence.repo.WagerRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.sql.ResultSet;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class WagerLoungeSyncServiceTest {
    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void stakeAndPlacementFollowFirstJoinAndLastExit() throws Exception {
        var wagers = mock(WagerRepository.class);
        var events = mock(EventRepository.class);
        var jdbc = mock(JdbcTemplate.class);
        var ledger = mock(TokenLedgerService.class);
        var audit = mock(WagerEditAuditService.class);
        var service = new WagerLoungeSyncService(wagers, events, jdbc, ledger,
                new WagerPlacementService(jdbc), audit);
        UUID user = UUID.randomUUID(), event = UUID.randomUUID(), domain = UUID.randomUUID();
        UUID id = UUID.randomUUID(), first = UUID.randomUUID(), second = UUID.randomUUID();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user.toString(), null, List.of()));
        var wager = new WagerEntity();
        wager.setId(id);
        wager.setUserId(user);
        wager.setEventId(event);
        wager.setDomainId(domain);
        wager.setCustomizationStatus("COMPLETE");
        wager.setStakeTokens(10);
        var scheduled = new EventEntity();
        scheduled.setStatus(EventStatus.SCHEDULED);
        when(events.lockById(event)).thenReturn(Optional.of(scheduled));
        when(wagers.findAllByWagerId(id)).thenReturn(List.of(wager));
        when(wagers.lockByEventIdAndId(event, id)).thenReturn(Optional.of(wager));
        var row = mock(ResultSet.class);
        when(row.getObject("event_id", UUID.class)).thenReturn(event);
        when(row.getObject("domain_id", UUID.class)).thenReturn(domain);
        when(row.getBoolean("is_active")).thenReturn(true);
        when(jdbc.query(anyString(), any(RowMapper.class), eq(user), any(UUID.class)))
                .thenAnswer(call -> List.of(call.<RowMapper<?>>getArgument(1).mapRow(row, 0)));
        when(jdbc.queryForList(anyString(), eq(UUID.class), eq(event), eq(id)))
                .thenReturn(List.of(), List.of(first), List.of(first, second), List.of(second));

        when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq(user), eq(event), eq(id)))
                .thenReturn(true, true, true, false, false, true);
        service.join(id, first);
        assertEquals(WagerStatus.PLACED, wager.getStatus());
        service.join(id, second);
        service.sync(id, Set.of(second));
        assertEquals(WagerStatus.PLACED, wager.getStatus());
        verify(ledger).reconcileStakeTo(user, domain, event, id, 10);
        verifyNoMoreInteractions(ledger);
        service.sync(id, Set.of());
        assertEquals(WagerStatus.CREATED, wager.getStatus());
        service.sync(id, Set.of());
        verify(ledger).reconcileStakeTo(user, domain, event, id, 0);
        service.sync(id, Set.of(first));
        assertEquals(WagerStatus.PLACED, wager.getStatus());
        verify(ledger, times(2)).reconcileStakeTo(user, domain, event, id, 10);
        verify(audit, times(3)).record(eq(user), eq(wager), any(), any(), eq("lounge_registration_changed"), isNull());
    }

    @Test
    @EnabledIfSystemProperty(named = "wager.test.port", matches = "[0-9]+")
    void placementRequiresActiveMembershipAndAnExplicitLinkForThisWager() {
        String url = "jdbc:postgresql://127.0.0.1:" + System.getProperty("wager.test.port") + "/wager_test";
        var source = new SingleConnectionDataSource(url, "postgres", "local_test_only", true);
        try {
            var jdbc = new JdbcTemplate(source);
            jdbc.execute("CREATE TEMP TABLE event_lounges(id uuid, event_id uuid)");
            jdbc.execute("CREATE TEMP TABLE lounge_entries(event_lounge_id uuid, user_id uuid, left_at timestamptz)");
            jdbc.execute("CREATE TEMP TABLE wager_in_lounge(event_lounge_id uuid, wager_event_id uuid, wager_id uuid)");
            var placement = new WagerPlacementService(jdbc);
            UUID event = UUID.randomUUID(), user = UUID.randomUUID(), wager = UUID.randomUUID();
            UUID first = UUID.randomUUID(), second = UUID.randomUUID();
            for (UUID lounge : List.of(first, second)) {
                jdbc.update("INSERT INTO event_lounges VALUES (?, ?)", lounge, event);
                jdbc.update("INSERT INTO lounge_entries VALUES (?, ?, NULL)", lounge, user);
            }
            assertEquals(WagerStatus.CREATED, placement.resolve(event, wager, user));
            for (UUID lounge : List.of(first, second)) {
                jdbc.update("INSERT INTO wager_in_lounge VALUES (?, ?, ?)", lounge, event, wager);
            }
            assertEquals(WagerStatus.PLACED, placement.resolve(event, wager, user));
            assertEquals(WagerStatus.CREATED, placement.resolve(event, UUID.randomUUID(), user));
            assertEquals(WagerStatus.CREATED, placement.resolve(event, wager, UUID.randomUUID()));
            jdbc.update("UPDATE lounge_entries SET left_at = now() WHERE event_lounge_id = ?", first);
            assertEquals(WagerStatus.PLACED, placement.resolve(event, wager, user));
            jdbc.update("DELETE FROM wager_in_lounge WHERE event_lounge_id = ?", second);
            assertEquals(WagerStatus.CREATED, placement.resolve(event, wager, user));
        } finally {
            source.destroy();
        }
    }
}
