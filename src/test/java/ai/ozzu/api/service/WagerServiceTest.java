package ai.ozzu.api.service;

import ai.ozzu.api.exceptions.BadRequestException;
import ai.ozzu.api.generated.model.WagerCreateCardRequest;
import ai.ozzu.api.generated.model.WagerCreateRequest;
import ai.ozzu.api.persistence.entity.*;
import ai.ozzu.api.persistence.enums.EventStatus;
import ai.ozzu.api.persistence.enums.WagerStatus;
import ai.ozzu.api.persistence.repo.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.MockitoAnnotations;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WagerServiceTest {
    @Mock EventRepository events;
    @Mock WagerRepository wagers;
    @Mock WagerCardRepository cards;
    @Mock WagerCardBindingRepository bindings;
    @Mock WagerCardTypeRepository types;
    @Mock WagerCardTypeBindingRepository typeBindings;
    @Mock UserRepository users;
    @Mock DomainRepository domains;
    @Mock TokenLedgerService ledger;
    @Mock WagerEditAuditService audit;
    @Mock WagerInLoungeRepository lounges;
    @Mock WagerPlacementService placement;
    @Mock UserNotificationService notifications;
    @Spy ObjectMapper mapper = new ObjectMapper();
    @Spy @InjectMocks WagerService service;

    final UUID user = UUID.randomUUID(), event = UUID.randomUUID(), domain = UUID.randomUUID();
    final UUID type = UUID.randomUUID();
    final EventEntity locked = new EventEntity();
    final WagerCreateRequest request = new WagerCreateRequest("Updated", 10,
            List.of(new WagerCreateCardRequest(type)));

    private AutoCloseable mocks;

    @AfterEach
    void closeMocks() throws Exception {
        if (mocks != null) {
            mocks.close();
        }
    }

    @BeforeEach
    void setup() {
        mocks = MockitoAnnotations.openMocks(this);
        when(placement.resolve(eq(event), any(), eq(user))).thenReturn(WagerStatus.CREATED);
        locked.setId(event);
        locked.setStatus(EventStatus.SCHEDULED);
        when(events.lockById(event)).thenReturn(Optional.of(locked));
        when(events.findByIdAndDomainId(event, domain)).thenReturn(Optional.of(locked));
        when(users.findById(user)).thenReturn(Optional.of(new UserEntity()));
        when(domains.findById(domain)).thenReturn(Optional.of(new DomainEntity()));
        when(types.findById(type)).thenReturn(Optional.of(new WagerCardTypeEntity()));
        // Isolate lifecycle behavior from the six-card configuration.
        doReturn("COMPLETE").when(service).resolveCustomizationStatus(domain, request);
        when(wagers.saveAndFlush(any(WagerEntity.class))).thenAnswer(call -> {
            WagerEntity row = call.getArgument(0);
            if (row.getId() == null) row.setId(UUID.randomUUID());
            return row;
        });
    }

    @Test
    void repeatedSubmissionEditsPlacedWagerInPlace() {
        WagerEntity row = new WagerEntity();
        row.setId(UUID.randomUUID());
        row.setUserId(user);
        row.setEventId(event);
        row.setDomainId(domain);
        row.setStatus(WagerStatus.PLACED);
        when(wagers.findByUserIdAndEventIdAndDeletedFalse(user, event)).thenReturn(Optional.of(row));
        when(wagers.findAllByWagerId(row.getId())).thenReturn(List.of(row));
        when(placement.resolve(event, row.getId(), user)).thenReturn(WagerStatus.PLACED);
        UUID original = row.getId();
        for (int i = 0; i < 2; i++) {
            assertEquals(original, service.create(domain, event, user, null, request).getId());
            assertEquals(WagerStatus.PLACED, row.getStatus());
        }
        verify(ledger, times(2)).reconcileStakeTo(user, domain, event, original, 10);
        assertEquals("Updated", row.getName());
    }

    @Test
    void canceledHistoryGetsNewId() {
        WagerEntity old = new WagerEntity();
        old.setId(UUID.randomUUID());
        old.setStatus(WagerStatus.CANCELED);
        when(wagers.findByUserIdAndEventIdAndStatusAndDeletedFalseOrderByUpdatedAtDesc(
                eq(user), eq(event), eq(WagerStatus.CANCELED), any())).thenReturn(List.of(old));
        var result = service.create(domain, event, user, null, request);
        assertNotNull(result.getId());
        assertEquals("CREATED", result.getStatus().toString());
        verify(ledger).reconcileStakeTo(user, domain, event, result.getId(), 0);
        assertNotEquals(old.getId(), result.getId());
        assertEquals(WagerStatus.CANCELED, old.getStatus());
        verify(audit).record(eq(user), any(), isNull(), isNull(), eq("canceled_wager_replaced"), eq(old.getId()));
        verify(cards, never()).deleteByWager_Id(old.getId());
    }

    @ParameterizedTest
    @EnumSource(value = EventStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "SCHEDULED")
    void closedEventRejectsWrites(EventStatus status) {
        locked.setStatus(status);
        assertThrows(BadRequestException.class, () -> service.create(domain, event, user, null, request));
        verifyNoInteractions(wagers, cards, ledger);
    }

    // Run with -Dwager.test.port=<localhost port> against a disposable PostgreSQL
    // database named wager_test. All DDL and data roll back with the transaction.
    @Test
    @EnabledIfSystemProperty(named = "wager.test.port", matches = "[0-9]+")
    void postgresReplacesCanceledHistoryAndEditsOnlyTheCurrentWager() {
        var config = new Configuration().addAnnotatedClass(WagerEntity.class)
                .setProperty("hibernate.connection.url", "jdbc:postgresql://127.0.0.1:"
                        + System.getProperty("wager.test.port") + "/wager_test")
                .setProperty("hibernate.connection.username", "postgres")
                .setProperty("hibernate.connection.password", "local_test_only");
        try (var factory = config.buildSessionFactory(); var session = factory.openSession()) {
            var tx = session.beginTransaction();
            try {
                session.doWork(connection -> {
                    try (var ddl = connection.createStatement()) {
                        ddl.execute("""
                            CREATE SCHEMA wager_regression;
                            SET LOCAL search_path TO wager_regression;
                            CREATE TYPE wager_status AS ENUM ('CREATED','PLACED','LOCKED','SETTLED','CANCELED');
                            CREATE TYPE wager_outcome AS ENUM ('PENDING','WON','LOST','VOID');
                            CREATE TABLE wagers (
                                event_id uuid, id uuid, user_id uuid NOT NULL, domain_id uuid NOT NULL,
                                name text, status wager_status NOT NULL, outcome wager_outcome,
                                stake_tokens int, payout_tokens int, narrative jsonb, internal_properties jsonb,
                                is_celebrity boolean, celebrity_label text, customization_status text,
                                created_at timestamptz, updated_at timestamptz, canceled_at timestamptz,
                                is_deleted boolean NOT NULL, deleted_at timestamptz,
                                PRIMARY KEY (event_id, id)
                            ) PARTITION BY HASH (event_id);
                            CREATE TABLE wagers_0 PARTITION OF wagers FOR VALUES WITH (MODULUS 1, REMAINDER 0);
                            CREATE UNIQUE INDEX uq_wagers_current_user_event ON wagers(event_id, user_id)
                                WHERE is_deleted = false AND status <> 'CANCELED'::wager_status;
                            """);
                    }
                });
                var repo = new JpaRepositoryFactory(session).getRepository(WagerRepository.class);
                var realService = spy(new WagerService(events, repo, cards, bindings, types, typeBindings,
                        null, null, null, null, users, domains, ledger, audit, placement, mapper, lounges,
                        notifications, null));
                doReturn("COMPLETE").when(realService).resolveCustomizationStatus(domain, request);
                UUID first = realService.create(domain, event, user, null, request).getId();
                session.clear();
                var placed = repo.findByUserIdAndEventIdAndDeletedFalse(user, event).orElseThrow();
                assertEquals(WagerStatus.CREATED, placed.getStatus());
                placed.setStatus(WagerStatus.CANCELED);
                repo.saveAndFlush(placed);
                session.clear();
                assertTrue(repo.findByUserIdAndEventIdAndDeletedFalse(user, event).isEmpty());
                UUID replacement = realService.create(domain, event, user, null, request).getId();
                assertNotEquals(first, replacement);
                session.clear();
                request.setName("Edited after placement");
                assertEquals(replacement, realService.create(domain, event, user, null, request).getId());
                session.clear();
                var current = repo.findByUserIdAndEventIdAndDeletedFalse(user, event).orElseThrow();
                assertEquals("Edited after placement", current.getName());
                assertEquals(WagerStatus.CREATED, current.getStatus());
                assertEquals(WagerStatus.CANCELED, repo.findByEventIdAndId(event, first).orElseThrow().getStatus());
                assertEquals(2, repo.count());
                // A second active row must fail even if a writer bypasses the service.
                session.doWork(connection -> {
                    try (var insert = connection.prepareStatement("""
                            INSERT INTO wagers(event_id, id, domain_id, user_id, status, is_deleted)
                            VALUES (?, gen_random_uuid(), ?, ?, 'CREATED', false)
                            """)) {
                        insert.setObject(1, event);
                        insert.setObject(2, domain);
                        insert.setObject(3, user);
                        var duplicate = assertThrows(java.sql.SQLException.class, insert::executeUpdate);
                        assertEquals("23505", duplicate.getSQLState());
                    }
                });
            } finally {
                tx.rollback();
            }
        }
    }
}
