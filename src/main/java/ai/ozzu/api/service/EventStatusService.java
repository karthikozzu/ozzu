package ai.ozzu.api.service;

import ai.ozzu.api.generated.model.EventStatusUpdateResponse;
import ai.ozzu.api.persistence.entity.EventEntity;
import ai.ozzu.api.persistence.entity.WagerEntity;
import ai.ozzu.api.persistence.enums.EventStatus;
import ai.ozzu.api.persistence.enums.WagerOutcome;
import ai.ozzu.api.persistence.enums.WagerStateEventEntity;
import ai.ozzu.api.persistence.enums.WagerStatus;
import ai.ozzu.api.persistence.repo.EventRepository;
import ai.ozzu.api.persistence.repo.WagerRepository;
import ai.ozzu.api.persistence.repo.WagerStateEventRepository;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class EventStatusService {

    private final EventRepository eventRepo;
    private final WagerRepository wagerRepo;
    private final WagerStateEventRepository wagerStateEventRepo;
    private final WagerSettlementService wagerSettlementService;
    private final TokenLedgerService tokenLedgerService;

    public EventStatusService(
            EventRepository eventRepo,
            WagerRepository wagerRepo,
            WagerStateEventRepository wagerStateEventRepo,
            WagerSettlementService wagerSettlementService,
            TokenLedgerService tokenLedgerService
    ) {
        this.eventRepo = eventRepo;
        this.wagerRepo = wagerRepo;
        this.wagerStateEventRepo = wagerStateEventRepo;
        this.wagerSettlementService = wagerSettlementService;
        this.tokenLedgerService = tokenLedgerService;
    }

    @Transactional
    public EventStatusUpdateResponse changeEventStatus(
            UUID domainId,
            UUID eventId,
            EventStatus newStatus,
            UUID actorUserId
    ) {
        EventEntity event = eventRepo.lockById(eventId)
                .filter(e -> e.getDomain() != null && domainId.equals(e.getDomain().getId()))
                .orElseThrow(() -> new EntityNotFoundException("Event not found"));

        EventStatus oldStatus = event.getStatus();

        if (oldStatus == newStatus) {
            // Retry unfinished work, including rows normalized by the migration.
            int settled = newStatus == EventStatus.COMPLETED
                    ? wagerSettlementService.settleEvent(eventId, actorUserId) : 0;
            int canceled = newStatus == EventStatus.CANCELED
                    ? voidOpenWagers(eventId, actorUserId) : 0;
            return buildResponse(event, oldStatus, 0, settled, canceled);
        }

        if (!EventStatus.canTransition(oldStatus, newStatus)) {
            throw new IllegalStateException(
                    "Invalid event transition " + oldStatus + " → " + newStatus
            );
        }

        int settledWagersCount = 0;
        int canceledWagersCount = 0;

        // Same event write lock used by create/cancel/discard/lounge sync.
        // Non-SCHEDULED event status prevents user edits; no wager LOCKED write.
        event.setStatus(newStatus);
        event.setCanceled(newStatus == EventStatus.CANCELED);
        event.setCompleted(newStatus == EventStatus.COMPLETED);
        EventEntity saved = eventRepo.saveAndFlush(event);

        if (newStatus == EventStatus.COMPLETED) {
            settledWagersCount = wagerSettlementService.settleEvent(eventId, actorUserId);
        }
        if (newStatus == EventStatus.CANCELED) {
            canceledWagersCount = voidOpenWagers(eventId, actorUserId);
        }

        return buildResponse(
                saved,
                oldStatus,
                0, // Compatibility field: no wagers transition to LOCKED.
                settledWagersCount,
                canceledWagersCount
        );
    }

    private int voidOpenWagers(UUID eventId, UUID actorUserId) {
        int count = 0;

        count += cancelWagersByStatus(eventId, WagerStatus.CREATED, actorUserId);
        count += cancelWagersByStatus(eventId, WagerStatus.PLACED, actorUserId);

        return count;
    }

    private int cancelWagersByStatus(
            UUID eventId,
            WagerStatus currentStatus,
            UUID actorUserId
    ) {
        List<WagerEntity> wagers =
                wagerRepo.lockByEventIdAndStatus(eventId, currentStatus);

        int count = 0;

        for (WagerEntity wager : wagers) {
            WagerStatus oldStatus = wager.getStatus();

            if (!WagerStatus.canTransition(oldStatus, WagerStatus.CANCELED)) {
                continue;
            }

            wager.setStatus(WagerStatus.CANCELED);
            wager.setOutcome(WagerOutcome.VOID);
            wager.setPayoutTokens(0);
            wager.setUpdatedAt(OffsetDateTime.now());

            wagerStateEventRepo.save(
                    WagerStateEventEntity.of(
                            wager,
                            oldStatus,
                            WagerStatus.CANCELED,
                            actorUserId,
                            "event_canceled",
                            Map.of(
                                    "eventId", eventId.toString(),
                                    "outcome", WagerOutcome.VOID.name(),
                                    "source", "event_status_service"
                            )
                    )
            );

            // Only completed, registered wagers have a stake debit.
            if (oldStatus == WagerStatus.PLACED
                    && "COMPLETE".equals(wager.getCustomizationStatus())
                    && wager.getStakeTokens() > 0) {
                tokenLedgerService.creditRefundOnce(
                        wager.getUserId(),
                        wager.getDomainId(),
                        wager.getEventId(),
                        wager.getId(),
                        wager.getStakeTokens(),
                        "wager_refund_" + wager.getEventId() + "_" + wager.getId()
                );
            }

            count++;
        }

        return count;
    }

    private EventStatusUpdateResponse buildResponse(
            EventEntity event,
            EventStatus previousStatus,
            int lockedWagersCount,
            int settledWagersCount,
            int canceledWagersCount
    ) {
        EventStatusUpdateResponse response = new EventStatusUpdateResponse();

        response.setId(event.getId());
        response.setDomainId(event.getDomain().getId());
        response.setStatus(
                ai.ozzu.api.generated.model.EventStatus.valueOf(event.getStatus().name())
        );
        response.setPreviousStatus(
                ai.ozzu.api.generated.model.EventStatus.valueOf(previousStatus.name())
        );
        response.setLockedWagersCount(lockedWagersCount);
        response.setSettledWagersCount(settledWagersCount);
        response.setCanceledWagersCount(canceledWagersCount);
        response.setTimeUpdated(event.getUpdatedAt());

        return response;
    }
}