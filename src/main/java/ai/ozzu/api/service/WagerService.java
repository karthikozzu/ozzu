package ai.ozzu.api.service;

import ai.ozzu.api.exceptions.BadRequestException;
import ai.ozzu.api.exceptions.MissingFieldException;
import ai.ozzu.api.generated.model.Wager;
import ai.ozzu.api.generated.model.WagerCard;
import ai.ozzu.api.generated.model.WagerCardBinding;
import ai.ozzu.api.generated.model.WagerCreateCardBindingRequest;
import ai.ozzu.api.generated.model.WagerCreateCardRequest;
import ai.ozzu.api.generated.model.WagerCreateRequest;
import ai.ozzu.api.generated.model.WagerEnteredEventLounge;
import ai.ozzu.api.persistence.entity.ConceptTermEntity;
import ai.ozzu.api.persistence.entity.DomainEntity;
import ai.ozzu.api.persistence.entity.EventEntity;
import ai.ozzu.api.persistence.entity.LoungeEntryEntity;
import ai.ozzu.api.persistence.entity.PlayerEntity;
import ai.ozzu.api.persistence.entity.ScopedReferentEntity;
import ai.ozzu.api.persistence.entity.TeamEntity;
import ai.ozzu.api.persistence.entity.UserEntity;
import ai.ozzu.api.persistence.entity.WagerCardBindingEntity;
import ai.ozzu.api.persistence.entity.WagerCardEntity;
import ai.ozzu.api.persistence.entity.WagerCardTypeBindingEntity;
import ai.ozzu.api.persistence.entity.WagerCardTypeEntity;
import ai.ozzu.api.persistence.entity.WagerEntity;
import ai.ozzu.api.persistence.entity.WagerInLoungeEntity;
import ai.ozzu.api.persistence.enums.EventStatus;
import ai.ozzu.api.persistence.enums.TokenTxnType;
import ai.ozzu.api.persistence.enums.WagerStatus;
import ai.ozzu.api.persistence.repo.ConceptTermRepository;
import ai.ozzu.api.persistence.repo.DomainRepository;
import ai.ozzu.api.persistence.repo.EventRepository;
import ai.ozzu.api.persistence.repo.LoungeEntryRepository;
import ai.ozzu.api.persistence.repo.PlayerRepository;
import ai.ozzu.api.persistence.repo.ScopedReferentRepository;
import ai.ozzu.api.persistence.repo.TeamRepository;
import ai.ozzu.api.persistence.repo.TokenLedgerRepository;
import ai.ozzu.api.persistence.repo.UserRepository;
import ai.ozzu.api.persistence.repo.WagerCardBindingRepository;
import ai.ozzu.api.persistence.repo.WagerCardRepository;
import ai.ozzu.api.persistence.repo.WagerCardTypeBindingRepository;
import ai.ozzu.api.persistence.repo.WagerCardTypeRepository;
import ai.ozzu.api.persistence.repo.WagerInLoungeRepository;
import ai.ozzu.api.persistence.repo.WagerRepository;
import ai.ozzu.api.utils.CursorHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.openapitools.jackson.nullable.JsonNullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class WagerService {

    private static final Logger log = LoggerFactory.getLogger(WagerService.class);

    private static final String CUSTOMIZATION_COMPLETE = "COMPLETE";
    private static final String CUSTOMIZATION_INCOMPLETE = "INCOMPLETE";
    private static final String CARD_STATUS_IN_PLAY = "In Play";

    private final EventRepository eventRepo;
    private final WagerRepository wagerRepo;
    private final WagerCardRepository wagerCardRepo;
    private final WagerCardBindingRepository wagerCardBindingRepo;
    private final WagerCardTypeRepository wagerCardTypeRepo;
    private final WagerCardTypeBindingRepository wagerCardTypeBindingRepo;
    private final ScopedReferentRepository scopedReferentRepo;
    private final PlayerRepository playerRepo;
    private final TeamRepository teamRepo;
    private final ConceptTermRepository conceptTermRepo;
    private final UserRepository userRepo;
    private final DomainRepository domainRepo;
    private final TokenLedgerService tokenLedgerService;
    private final WagerEditAuditService wagerEditAuditService;

    private final TokenLedgerRepository tokenLedgerRepository;
    private final ObjectMapper objectMapper;
    private final WagerInLoungeRepository wagerInLoungeRepo;
    private final LoungeEntryRepository loungeEntryRepository;

    private final UserNotificationService userNotificationService;

    public WagerService(
            EventRepository eventRepo,
            WagerRepository wagerRepo,
            WagerCardRepository wagerCardRepo,
            WagerCardBindingRepository wagerCardBindingRepo,
            WagerCardTypeRepository wagerCardTypeRepo,
            WagerCardTypeBindingRepository wagerCardTypeBindingRepo,
            ScopedReferentRepository scopedReferentRepo,
            PlayerRepository playerRepo,
            TeamRepository teamRepo,
            ConceptTermRepository conceptTermRepo,
            UserRepository userRepo,
            DomainRepository domainRepo,
            TokenLedgerService tokenLedgerService,
            WagerEditAuditService wagerEditAuditService,
            ObjectMapper objectMapper,
            WagerInLoungeRepository wagerInLoungeRepo,
            LoungeEntryRepository loungeEntryRepository,
            UserNotificationService userNotificationService,
            TokenLedgerRepository tokenLedgerRepository
    ) {
        this.eventRepo = eventRepo;
        this.wagerRepo = wagerRepo;
        this.wagerCardRepo = wagerCardRepo;
        this.wagerCardBindingRepo = wagerCardBindingRepo;
        this.wagerCardTypeRepo = wagerCardTypeRepo;
        this.wagerCardTypeBindingRepo = wagerCardTypeBindingRepo;
        this.scopedReferentRepo = scopedReferentRepo;
        this.playerRepo = playerRepo;
        this.teamRepo = teamRepo;
        this.conceptTermRepo = conceptTermRepo;
        this.userRepo = userRepo;
        this.domainRepo = domainRepo;
        this.tokenLedgerService = tokenLedgerService;
        this.wagerEditAuditService = wagerEditAuditService;
        this.objectMapper = objectMapper;
        this.wagerInLoungeRepo = wagerInLoungeRepo;
        this.loungeEntryRepository = loungeEntryRepository;
        this.userNotificationService = userNotificationService;
        this.tokenLedgerRepository = tokenLedgerRepository;
    }

    @Transactional
    public Wager create(UUID domainId, UUID eventId, WagerCreateRequest req) {
        UUID userId = currentUserId();
        return create(domainId, eventId, userId, null, req);
    }

    @Transactional
    public Wager create(UUID domainId, UUID eventId, String idemKey, WagerCreateRequest req) {
        UUID userId = currentUserId();
        return create(domainId, eventId, userId, idemKey, req);
    }

    @Transactional
    public Wager create(
            UUID domainId,
            UUID eventId,
            UUID userId,
            String idemKey,
            WagerCreateRequest req
    ) {
        validateCreateRequest(req);

        log.info(
                "wager.create.start domainId={} eventId={} userId={} idemKeyPresent={} cardCount={}",
                domainId,
                eventId,
                userId,
                idemKey != null && !idemKey.isBlank(),
                req.getWagerCards() != null ? req.getWagerCards().size() : 0
        );

        // Lock event before any wager write; event LIVE transitions must use this lock too.
        EventEntity event = eventRepo.lockById(eventId)
                .orElseThrow(() -> new IllegalArgumentException("Invalid event/domain"));
        if (!Objects.equals(eventId, event.getId())) {
            throw new IllegalStateException("Locked event does not match requested eventId");
        }
        if (eventRepo.findByIdAndDomainId(eventId, domainId).isEmpty()) {
            throw new IllegalArgumentException("Invalid event/domain");
        }

        if (event.getStatus() != EventStatus.SCHEDULED) {
            throw new BadRequestException(
                    "Wagers can be created or modified only when event is SCHEDULED. Current event status: "
                            + event.getStatus()
            );
        }

        UserEntity user = userRepo.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Invalid userId"));

        DomainEntity domain = domainRepo.findById(domainId)
                .orElseThrow(() -> new IllegalArgumentException("Invalid domainId"));

        int stake = req.getStakeTokens() != null ? req.getStakeTokens() : 0;
        String customizationStatus = resolveCustomizationStatus(domainId, req);

        if (CUSTOMIZATION_COMPLETE.equals(customizationStatus) && stake < 0) {
            throw new BadRequestException("stakeTokens must be greater than or equal to 0");
        }

        WagerEntity wager = wagerRepo
                .findByUserIdAndEventIdAndDeletedFalse(userId, eventId)
                .orElseGet(WagerEntity::new);

        boolean existingWager = wager.getId() != null;
        WagerStatus previousStatus = existingWager ? wager.getStatus() : null;
        UUID replacementOf = null;
        String beforeSnapshot = null;
        if (!existingWager) {
            replacementOf = wagerRepo
                    .findByUserIdAndEventIdAndStatusAndDeletedFalseOrderByUpdatedAtDesc(
                            userId, eventId, WagerStatus.CANCELED, PageRequest.of(0, 1))
                    .stream().map(WagerEntity::getId).findFirst().orElse(null);
        }


        if (existingWager) {
            log.info(
                    "wager.update.existing.keepId domainId={} eventId={} userId={} wagerId={} oldStatus={} oldCustomizationStatus={}",
                    domainId,
                    eventId,
                    userId,
                    wager.getId(),
                    wager.getStatus(),
                    wager.getCustomizationStatus()
            );

            if (wager.getStatus() != WagerStatus.CREATED
                    && wager.getStatus() != WagerStatus.PLACED) {
                throw new BadRequestException(
                        "Only CREATED or PLACED wagers can be edited. Current status: " + wager.getStatus()
                );
            }

            assertWagerContext(wager, domainId, eventId, userId);
            if (wagerRepo.findAllByWagerId(wager.getId()).size() != 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Ambiguous wager ID");
            }
            beforeSnapshot = wagerEditAuditService.snapshot(eventId, wager.getId());

            /*
             * Replace cards/bindings but keep same wager.id.
             */
            wagerCardBindingRepo.deleteByWagerCard_Wager_Id(wager.getId());
            wagerCardRepo.deleteByWager_Id(wager.getId());
            wagerCardBindingRepo.flush();
            wagerCardRepo.flush();
        } else {
            wager.setEventId(eventId);
            wager.setDomainId(domainId);
            wager.setUserId(userId);
        }

        wager.setName(req.getName());
        wager.setStakeTokens(stake);
        wager.setStatus(WagerStatus.CREATED);
        wager.setCustomizationStatus(customizationStatus);
        Map<String, Object> properties = new HashMap<>(
                req.getInternalProperties() != null ? req.getInternalProperties() : Map.of());
        properties.remove("replacesWagerId");
        if (existingWager) {
            Object originalReference = jsonStringToMap(wager.getInternalProperties()).get("replacesWagerId");
            if (originalReference != null) {
                properties.put("replacesWagerId", originalReference);
            }
        } else if (replacementOf != null) {
            properties.put("replacesWagerId", replacementOf.toString());
        }
        wager.setInternalProperties(mapToJsonString(properties));
        wager.setUpdatedAt(OffsetDateTime.now());

        wager = wagerRepo.saveAndFlush(wager);
        assertWagerContext(wager, domainId, eventId, userId);

        createCardsAndBindings(domainId, eventId, wager, req);

        try {
            tokenLedgerService.reconcileStakeTo(userId, domainId, eventId, wager.getId(),
                    CUSTOMIZATION_COMPLETE.equals(customizationStatus) ? stake : 0);
            if (CUSTOMIZATION_COMPLETE.equals(customizationStatus)) {

                WagerStatus oldStatus = wager.getStatus();

                if (!WagerStatus.canTransition(oldStatus, WagerStatus.PLACED)) {
                    throw new IllegalStateException(
                            "Invalid transition " + oldStatus + " → " + WagerStatus.PLACED
                    );
                }

                wager.setStatus(WagerStatus.PLACED);
            } else {
                wager.setStatus(WagerStatus.CREATED);
            }

            wager.setUpdatedAt(OffsetDateTime.now());
            wager = wagerRepo.saveAndFlush(wager);
            assertWagerContext(wager, domainId, eventId, userId);

            wagerCardRepo.flush();
            wagerCardBindingRepo.flush();
            wagerEditAuditService.record(userId, wager, previousStatus, beforeSnapshot,
                    existingWager ? "wager_edited" : replacementOf != null ? "canceled_wager_replaced" : "wager_created",
                    replacementOf);
            linkExistingLoungeEntriesToWager(wager);
            syncWagerNotification(userId, domainId, eventId, wager, event);
            log.info(
                    "wager.create.success domainId={} eventId={} wagerId={} userId={} stakeTokens={} customizationStatus={} status={}",
                    domainId,
                    eventId,
                    wager.getId(),
                    userId,
                    stake,
                    wager.getCustomizationStatus(),
                    wager.getStatus()
            );

        } catch (RuntimeException ex) {
            log.warn(
                    "wager.create.failed domainId={} eventId={} wagerId={} userId={} stakeTokens={} error={}",
                    domainId,
                    eventId,
                    wager.getId(),
                    userId,
                    stake,
                    ex.toString(),
                    ex
            );

            throw ex;
        }

        Map<UUID, List<WagerEnteredEventLounge>> enteredLoungesByWagerId =
                loadEnteredLoungesByWagerId(List.of(wager));

        return toApiModelWithCards(
                wager,
                enteredLoungesByWagerId.getOrDefault(wager.getId(), List.of())
        );
    }

    static void assertWagerContext(
            WagerEntity wager, UUID domainId, UUID eventId, UUID userId
    ) {
        if (wager == null
                || !Objects.equals(domainId, wager.getDomainId())
                || !Objects.equals(eventId, wager.getEventId())
                || !Objects.equals(userId, wager.getUserId())) {
            throw new IllegalStateException("Wager event/domain/user does not match create request");
        }
    }

    private void validateCreateRequest(WagerCreateRequest req) {
        if (req == null) {
            throw new BadRequestException("WagerCreateRequest is required");
        }

        if (req.getName() == null || req.getName().isBlank()) {
            throw new BadRequestException("name is required");
        }

        if (req.getStakeTokens() != null && req.getStakeTokens() < 0) {
            throw new BadRequestException("stakeTokens must be greater than or equal to 0");
        }

        if (req.getAcceptOddsSlippageBps() != null
                && (req.getAcceptOddsSlippageBps() < 0 || req.getAcceptOddsSlippageBps() > 10000)) {
            throw new BadRequestException("acceptOddsSlippageBps must be between 0 and 10000");
        }

        if (req.getWagerCards() == null || req.getWagerCards().isEmpty()) {
            throw new BadRequestException("wagerCards is required");
        }

        if (req.getWagerCards().size() > 6) {
            throw new BadRequestException("maximum 6 wagerCards are allowed: 1 foundation/winner card + 5 custom cards");
        }

        int foundationCardCount = 0;
        Set<UUID> cardTypeIds = new HashSet<>();
        Set<String> exactPredictionKeys = new HashSet<>();

        for (WagerCreateCardRequest card : req.getWagerCards()) {
            if (card == null || card.getWagerCardTypeId() == null) {
                throw new BadRequestException("wagerCardTypeId is required for every wagerCard");
            }

            if (!cardTypeIds.add(card.getWagerCardTypeId())) {
                throw new BadRequestException("All wagerCards must have distinct wagerCardTypeIds");
            }

            WagerCardTypeEntity cardType = wagerCardTypeRepo.findById(card.getWagerCardTypeId())
                    .orElseThrow(() -> new BadRequestException(
                            "Invalid wagerCardTypeId: " + card.getWagerCardTypeId()
                    ));

            if (isFoundationOrWinnerCard(cardType)) {
                foundationCardCount++;
            }

            if (card.getBindings() == null || card.getBindings().isEmpty()) {
                continue;
            }

            for (WagerCreateCardBindingRequest binding : card.getBindings()) {
                if (binding == null || binding.getWagerCardTypeBindingId() == null) {
                    throw new BadRequestException("wagerCardTypeBindingId is required for every customized binding");
                }

                boolean hasPick = hasCustomizationPick(binding);

                if (!hasPick) {
                    throw new BadRequestException(
                            "customized binding must include scopedReferentId, playerId, teamId, bindingValueId, value, or value in pickPayload"
                    );
                }

                String predictionKey = buildPredictionDuplicateKey(card, binding);

                if (!exactPredictionKeys.add(predictionKey)) {
                    throw new BadRequestException("Duplicate prediction is not allowed");
                }
            }
        }

        if (foundationCardCount > 1) {
            throw new BadRequestException("Only one winner/foundation card is allowed");
        }
    }

    private boolean hasValueInPayload(Object pickPayload) {
        if (pickPayload == null) {
            return false;
        }

        Map<String, Object> payload = toMap(pickPayload);

        Object selectedValue = payload.get("selectedValue");
        Object value = payload.get("value");
        Object selectedConceptTermId = payload.get("selectedConceptTermId");
        Object bindingValueId = payload.get("bindingValueId");

        return selectedValue != null
                || value != null
                || selectedConceptTermId != null
                || bindingValueId != null;
    }

    private String buildPredictionDuplicateKey(
            WagerCreateCardRequest card,
            WagerCreateCardBindingRequest binding
    ) {
        String actor;

        if (binding.getPlayerId() != null) {
            actor = "player:" + binding.getPlayerId();
        } else if (binding.getTeamId() != null) {
            actor = "team:" + binding.getTeamId();
        } else if (binding.getScopedReferentId() != null) {
            actor = "scopedReferent:" + binding.getScopedReferentId();
        } else {
            actor = "actor:none";
        }

        String concept = binding.getConceptId() != null
                ? binding.getConceptId().toString()
                : "concept:none";

        String selected;

        if (binding.getBindingValueId() != null) {
            selected = "bindingValue:" + binding.getBindingValueId();
        } else if (binding.getValue() != null && !binding.getValue().isBlank()) {
            selected = "value:" + binding.getValue().trim().toLowerCase();
        } else if (binding.getPickPayload() != null) {
            Map<String, Object> payload = toMap(binding.getPickPayload());

            Object selectedConceptTermId = payload.get("selectedConceptTermId");
            Object bindingValueId = payload.get("bindingValueId");
            Object selectedValue = payload.get("selectedValue");
            Object value = payload.get("value");

            if (selectedConceptTermId != null) {
                selected = "bindingValue:" + selectedConceptTermId;
            } else if (bindingValueId != null) {
                selected = "bindingValue:" + bindingValueId;
            } else if (selectedValue != null) {
                selected = "value:" + selectedValue.toString().trim().toLowerCase();
            } else if (value != null) {
                selected = "value:" + value.toString().trim().toLowerCase();
            } else {
                selected = "selected:none";
            }
        } else {
            selected = "selected:none";
        }

        return "cardType:" + card.getWagerCardTypeId()
                + "|concept:" + concept
                + "|" + actor
                + "|" + selected;
    }

    private boolean isFoundationOrWinnerCard(WagerCardTypeEntity cardType) {
        if (cardType == null) {
            return false;
        }

        if (Boolean.TRUE.equals(cardType.isFoundation())) {
            return true;
        }

        String name = cardType.getName();

        if (name != null) {
            String lower = name.toLowerCase();

            return lower.contains("winner")
                    || lower.contains("winning team")
                    || lower.contains("match winner");
        }

        return false;
    }

    // Package access allows direct unit tests of the completion rules.
    String resolveCustomizationStatus(UUID domainId, WagerCreateRequest req) {
        if (req == null || req.getWagerCards() == null
                || req.getWagerCards().size() != 6) {
            log.info("wager.customization.incomplete reason=cardCount expected=6 actual={}",
                    req == null || req.getWagerCards() == null ? 0 : req.getWagerCards().size());
            return CUSTOMIZATION_INCOMPLETE;
        }

        int foundationCount = 0;
        boolean allCardsComplete = true;
        Set<UUID> cardTypeIds = new HashSet<>();

        for (WagerCreateCardRequest card : req.getWagerCards()) {
            if (card == null || card.getWagerCardTypeId() == null
                    || !cardTypeIds.add(card.getWagerCardTypeId())) {
                return CUSTOMIZATION_INCOMPLETE;
            }

            WagerCardTypeEntity cardType = wagerCardTypeRepo.findById(card.getWagerCardTypeId())
                    .orElseThrow(() -> new BadRequestException(
                            "Invalid wagerCardTypeId: " + card.getWagerCardTypeId()
                    ));

            if (isFoundationOrWinnerCard(cardType)) {
                foundationCount++;
            }

            // Do not short-circuit: validate submitted IDs on every card.
            if (!CUSTOMIZATION_COMPLETE.equals(resolveCardCustomizationStatus(domainId, card))) {
                allCardsComplete = false;
            }
        }

        if (foundationCount != 1) {
            log.info("wager.customization.incomplete reason=foundationCount expected=1 actual={}",
                    foundationCount);
        }
        return foundationCount == 1 && allCardsComplete
                ? CUSTOMIZATION_COMPLETE
                : CUSTOMIZATION_INCOMPLETE;
    }

    String resolveCardCustomizationStatus(UUID domainId, WagerCreateCardRequest card) {
        List<WagerCardTypeBindingEntity> configuredBindings = wagerCardTypeBindingRepo
                .findByDomainIdAndWagerCardTypeId(domainId, card.getWagerCardTypeId());

        Set<UUID> configuredIds = configuredBindings.stream()
                .map(WagerCardTypeBindingEntity::getId)
                .collect(Collectors.toSet());
        Set<UUID> pickedIds = new HashSet<>();

        if (card.getBindings() != null) {
            for (WagerCreateCardBindingRequest binding : card.getBindings()) {
                if (binding == null || binding.getWagerCardTypeBindingId() == null) {
                    throw new BadRequestException(
                            "wagerCardTypeBindingId is required for every customized binding"
                    );
                }

                UUID bindingId = binding.getWagerCardTypeBindingId();
                if (!configuredIds.contains(bindingId)) {
                    throw new BadRequestException(
                            "Binding does not belong to the requested domain/card type: " + bindingId
                    );
                }

                if (hasCustomizationPick(binding)) {
                    pickedIds.add(bindingId);
                }
            }
        }

        // All configured bindings are required; there is no optional completion path.
        // No configured bindings (or no picks) must not pass vacuously.
        Set<UUID> missingIds = new HashSet<>(configuredIds);
        missingIds.removeAll(pickedIds);
        if (configuredIds.isEmpty() || !missingIds.isEmpty()) {
            log.info("wager.card.customization.incomplete domainId={} cardTypeId={} configuredCount={} pickedCount={} missingBindingIds={}",
                    domainId, card.getWagerCardTypeId(), configuredIds.size(), pickedIds.size(), missingIds);
            return CUSTOMIZATION_INCOMPLETE;
        }
        return CUSTOMIZATION_COMPLETE;
    }

    private boolean hasCustomizationPick(WagerCreateCardBindingRequest binding) {
        return binding.getScopedReferentId() != null
                || binding.getPlayerId() != null
                || binding.getTeamId() != null
                || binding.getBindingValueId() != null
                || (binding.getValue() != null && !binding.getValue().isBlank())
                || hasValueInPayload(binding.getPickPayload());
    }

    private void createCardsAndBindings(
            UUID domainId,
            UUID eventId,
            WagerEntity wager,
            WagerCreateRequest req
    ) {
        for (WagerCreateCardRequest cardReq : req.getWagerCards()) {
            WagerCardTypeEntity cardType = wagerCardTypeRepo.findById(cardReq.getWagerCardTypeId())
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Invalid wagerCardTypeId: " + cardReq.getWagerCardTypeId()
                    ));

            String cardCustomizationStatus =
                    resolveCardCustomizationStatus(domainId, cardReq);

            WagerCardEntity wagerCard = new WagerCardEntity();
            wagerCard.setWager(wager);
            wagerCard.setWagerCardType(cardType);
            wagerCard.setStatus(CARD_STATUS_IN_PLAY);
            wagerCard.setCustomizationStatus(cardCustomizationStatus);
            wagerCard.setEvaluateCardExpression(buildEvaluateCardExpression(cardReq));
            wagerCard.setInternalProperties("{}");

            wagerCard = wagerCardRepo.save(wagerCard);

            if (cardReq.getBindings() == null || cardReq.getBindings().isEmpty()) {
                continue;
            }

            for (WagerCreateCardBindingRequest bindingReq : cardReq.getBindings()) {
                createCardBinding(domainId, eventId, wager, wagerCard, bindingReq);
            }
        }
    }

    private String buildEvaluateCardExpression(WagerCreateCardRequest cardReq) {
        if (cardReq == null || cardReq.getBindings() == null || cardReq.getBindings().isEmpty()) {
            return null;
        }

        return cardReq.getBindings()
                .stream()
                .map(binding -> {
                    String concept = binding.getConceptId() != null
                            ? "concept:" + binding.getConceptId()
                            : "concept:from-card-type-binding";

                    String actor;

                    if (binding.getPlayerId() != null) {
                        actor = "player:" + binding.getPlayerId();
                    } else if (binding.getTeamId() != null) {
                        actor = "team:" + binding.getTeamId();
                    } else if (binding.getScopedReferentId() != null) {
                        actor = "scopedReferent:" + binding.getScopedReferentId();
                    } else {
                        actor = "actor:none";
                    }

                    String selected;

                    if (binding.getBindingValueId() != null) {
                        selected = "bindingValue:" + binding.getBindingValueId();
                    } else if (binding.getValue() != null && !binding.getValue().isBlank()) {
                        selected = "value:" + binding.getValue();
                    } else if (binding.getPickPayload() != null) {
                        Map<String, Object> payload = toMap(binding.getPickPayload());

                        Object selectedValue = payload.get("selectedValue");
                        Object value = payload.get("value");
                        Object bindingValueId = payload.get("bindingValueId");
                        Object selectedConceptTermId = payload.get("selectedConceptTermId");

                        if (selectedConceptTermId != null) {
                            selected = "bindingValue:" + selectedConceptTermId;
                        } else if (bindingValueId != null) {
                            selected = "bindingValue:" + bindingValueId;
                        } else if (selectedValue != null) {
                            selected = "value:" + selectedValue;
                        } else if (value != null) {
                            selected = "value:" + value;
                        } else {
                            selected = "value:none";
                        }
                    } else {
                        selected = "value:none";
                    }

                    return concept + "[" + actor + "]=" + selected;
                })
                .collect(Collectors.joining(" AND "));
    }

    private void createCardBinding(
            UUID domainId,
            UUID eventId,
            WagerEntity wager,
            WagerCardEntity wagerCard,
            WagerCreateCardBindingRequest bindingReq
    ) {
        WagerCardTypeBindingEntity typeBinding = wagerCardTypeBindingRepo
                .findById(bindingReq.getWagerCardTypeBindingId())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Invalid wagerCardTypeBindingId: " + bindingReq.getWagerCardTypeBindingId()
                ));

        WagerCardBindingEntity binding = new WagerCardBindingEntity();
        binding.setWagerCard(wagerCard);
        binding.setWagerCardTypeBinding(typeBinding);

        if (bindingReq.getConceptId() != null) {
            binding.setConceptTermId(bindingReq.getConceptId());
        } else if (typeBinding.getConceptTerm() != null) {
            binding.setConceptTermId(typeBinding.getConceptTerm().getId());
        }

        if (bindingReq.getScopedReferentId() != null) {
            ScopedReferentEntity scopedReferent = scopedReferentRepo.findById(bindingReq.getScopedReferentId())
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Invalid scopedReferentId: " + bindingReq.getScopedReferentId()
                    ));
            binding.setScopedReferent(scopedReferent);
        }

        if (bindingReq.getPlayerId() != null) {
            PlayerEntity player = playerRepo.findById(bindingReq.getPlayerId())
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Invalid playerId: " + bindingReq.getPlayerId()
                    ));
            binding.setPlayer(player);
        }

        if (bindingReq.getTeamId() != null) {
            TeamEntity team = teamRepo.findById(bindingReq.getTeamId())
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Invalid teamId: " + bindingReq.getTeamId()
                    ));
            binding.setTeam(team);
        }

        Map<String, Object> payload = new HashMap<>(toMap(bindingReq.getPickPayload()));

        UUID bindingValueId = resolveBindingValueId(bindingReq, payload);

        if (bindingValueId != null) {
            ConceptTermEntity bindingValue = conceptTermRepo
                    .findByIdAndDomain_Id(bindingValueId, domainId)
                    .orElse(null);

            if (bindingValue == null) {
                log.warn(
                        "wager.binding.invalidBindingValueId.ignored domainId={} eventId={} wagerId={} bindingValueId={}",
                        domainId,
                        eventId,
                        wager.getId(),
                        bindingValueId
                );

                payload.remove("selectedConceptTermId");
                payload.remove("bindingValueId");
            } else {
                binding.setBindingValue(bindingValue);
                payload.putIfAbsent("selectedConceptTermId", bindingValue.getId().toString());
                payload.putIfAbsent("selectedValue", bindingValue.getName());
            }
        }

        String value = resolveRequestValue(bindingReq, payload, binding);

        if (value != null && !value.isBlank()) {
            binding.setValue(value);
            binding.setEntityLabel(value);

            payload.putIfAbsent("value", value);
            payload.putIfAbsent("selectedValue", value);
        }

        if (bindingReq.getConceptId() != null) {
            payload.putIfAbsent("conceptId", bindingReq.getConceptId().toString());
        }

        if (binding.getTeam() != null) {
            binding.setEntityType("TEAM");
        } else if (binding.getPlayer() != null) {
            binding.setEntityType("PLAYER");
        } else if (binding.getScopedReferent() != null) {
            binding.setEntityType("SCOPED_REFERENT");
        } else if (binding.getValue() != null && !binding.getValue().isBlank()) {
            binding.setEntityType("VALUE");
        } else {
            throw new IllegalArgumentException(
                    "Invalid binding: must provide scopedReferentId, teamId, playerId, bindingValueId, or value"
            );
        }

        binding.setPickPayload(payload);
        lockOddsFromPayload(binding, payload);

        binding = wagerCardBindingRepo.save(binding);

        log.info(
                "wager.binding.saved domainId={} eventId={} wagerId={} cardId={} bindingId={} value={} bindingValueId={}",
                domainId,
                eventId,
                wager.getId(),
                wagerCard.getId(),
                binding.getId(),
                binding.getValue(),
                binding.getBindingValue() != null ? binding.getBindingValue().getId() : null
        );
    }

    private UUID resolveBindingValueId(
            WagerCreateCardBindingRequest bindingReq,
            Map<String, Object> payload
    ) {
        if (bindingReq.getBindingValueId() != null) {
            return bindingReq.getBindingValueId();
        }

        Object selectedConceptTermId = payload.get("selectedConceptTermId");

        if (selectedConceptTermId == null) {
            selectedConceptTermId = payload.get("bindingValueId");
        }

        if (selectedConceptTermId == null) {
            return null;
        }

        try {
            return UUID.fromString(selectedConceptTermId.toString());
        } catch (Exception ex) {
            throw new BadRequestException("Invalid selectedConceptTermId/bindingValueId in pickPayload");
        }
    }

    private String resolveRequestValue(
            WagerCreateCardBindingRequest bindingReq,
            Map<String, Object> payload,
            WagerCardBindingEntity binding
    ) {
        if (bindingReq.getValue() != null && !bindingReq.getValue().isBlank()) {
            return bindingReq.getValue();
        }

        Object selectedValue = payload.get("selectedValue");

        if (selectedValue != null && !selectedValue.toString().isBlank()) {
            return selectedValue.toString();
        }

        Object value = payload.get("value");

        if (value != null && !value.toString().isBlank()) {
            return value.toString();
        }

        if (binding.getBindingValue() != null) {
            return binding.getBindingValue().getName();
        }

        return null;
    }

    @Transactional(readOnly = true)
    public PageResult<Wager> getWagersPaginated(
            UUID domainId,
            Integer limit,
            String cursor,
            UUID userId
    ) {
        try {
            int effectiveLimit = limit == null || limit <= 0 ? 20 : Math.min(limit, 100);

            Pageable pageable = PageRequest.of(0, effectiveLimit + 1);
            List<WagerEntity> entityPage;

            if (cursor != null && !cursor.isBlank()) {
                var decoded = CursorHelper.decode(cursor);

                if (userId == null) {
                    entityPage = wagerRepo.findByDomainIdAfterCursor(
                            domainId,
                            decoded.getFirst(),
                            decoded.getSecond(),
                            pageable
                    );
                } else {
                    entityPage = wagerRepo.findByDomainIdAndUserIdAfterCursor(
                            domainId,
                            userId,
                            decoded.getFirst(),
                            decoded.getSecond(),
                            pageable
                    );
                }
            } else {
                if (userId == null) {
                    entityPage = wagerRepo.findByDomainIdAndDeletedFalseOrderByCreatedAtDesc(domainId, pageable);
                } else {
                    entityPage = wagerRepo.findByDomainIdAndUserIdAndDeletedFalseOrderByCreatedAtDesc(
                            domainId,
                            userId,
                            pageable
                    );
                }
            }

            boolean hasMore = entityPage.size() > effectiveLimit;

            if (hasMore) {
                entityPage = entityPage.subList(0, effectiveLimit);
            }

            Map<UUID, List<WagerEnteredEventLounge>> enteredLoungesByWagerId =
                    loadEnteredLoungesByWagerId(entityPage);

            List<Wager> wagers = entityPage.stream()
                    .map(wager -> toApiModelWithCards(
                            wager,
                            enteredLoungesByWagerId.getOrDefault(wager.getId(), List.of())
                    ))
                    .collect(Collectors.toList());

            String nextCursor = null;

            if (hasMore && !entityPage.isEmpty()) {
                WagerEntity last = entityPage.get(entityPage.size() - 1);
                nextCursor = CursorHelper.encode(last.getCreatedAt(), last.getId());
            }

            return new PageResult<>(wagers, nextCursor, hasMore);
        } catch (RuntimeException e) {
            log.error("Failed to fetch wagers for domainId={}", domainId, e);
            throw e;
        }
    }

    private Map<UUID, List<WagerEnteredEventLounge>> loadEnteredLoungesByWagerId(
            List<WagerEntity> wagers
    ) {
        if (wagers == null || wagers.isEmpty()) {
            return Map.of();
        }

        List<UUID> wagerIds = wagers.stream()
                .map(WagerEntity::getId)
                .toList();

        if (wagerIds.isEmpty()) {
            return Map.of();
        }

        return wagerInLoungeRepo.findEnteredLoungesForWagers(wagerIds)
                .stream()
                .map(row -> {
                    WagerEnteredEventLounge item = new WagerEnteredEventLounge();
                    item.setWagerId(row.getWagerId());
                    item.setEventId(row.getEventId());
                    item.setEventLoungeId(row.getEventLoungeId());
                    item.setLoungeId(row.getLoungeId());
                    item.setLoungeName(row.getLoungeName());
                    item.setTimeCreated(
                            row.getTimeCreated() != null
                                    ? OffsetDateTime.ofInstant(row.getTimeCreated(), ZoneOffset.UTC)
                                    : null
                    );
                    return item;
                })
                .collect(Collectors.groupingBy(WagerEnteredEventLounge::getWagerId));
    }

    private void linkExistingLoungeEntriesToWager(WagerEntity wager) {
        if (wager == null
                || wager.getId() == null
                || wager.getUserId() == null
                || wager.getEventId() == null) {
            return;
        }

        List<LoungeEntryEntity> loungeEntries =
                loungeEntryRepository.findAllByUser_IdAndEventLounge_Event_Id(
                        wager.getUserId(),
                        wager.getEventId()
                );

        if (loungeEntries == null || loungeEntries.isEmpty()) {
            log.info(
                    "wager.loungeEntry.link.none wagerId={} eventId={} userId={}",
                    wager.getId(),
                    wager.getEventId(),
                    wager.getUserId()
            );
            return;
        }

        for (LoungeEntryEntity loungeEntry : loungeEntries) {

            if (loungeEntry.getLeftAt() != null) {
                continue;
            }

            if (loungeEntry.getEventLounge() == null) {
                continue;
            }

            UUID eventLoungeId = loungeEntry.getEventLounge().getId();

            boolean alreadyLinked = wagerInLoungeRepo
                    .findByEventLounge_IdAndWager_Id(
                            eventLoungeId,
                            wager.getId()
                    )
                    .isPresent();

            if (alreadyLinked) {
                log.info(
                        "wager.loungeEntry.link.alreadyExists wagerId={} eventId={} userId={} eventLoungeId={}",
                        wager.getId(),
                        wager.getEventId(),
                        wager.getUserId(),
                        eventLoungeId
                );
                continue;
            }

            WagerInLoungeEntity wil = new WagerInLoungeEntity();
            wil.setEventLounge(loungeEntry.getEventLounge());
            wil.setWager(wager);
            wil.setCreatedAt(
                    loungeEntry.getJoinedAt() != null
                            ? loungeEntry.getJoinedAt()
                            : OffsetDateTime.now()
            );

            WagerInLoungeEntity saved = wagerInLoungeRepo.save(wil);

            log.info(
                    "wager.loungeEntry.linked wagerId={} eventId={} userId={} eventLoungeId={} wagerInLoungeId={}",
                    wager.getId(),
                    wager.getEventId(),
                    wager.getUserId(),
                    eventLoungeId,
                    saved.getId()
            );
        }

        wagerInLoungeRepo.flush();
    }

    private Wager toApiModelWithCards(WagerEntity wagerEntity) {
        return toApiModelWithCards(wagerEntity, List.of());
    }

    private Wager toApiModelWithCards(
            WagerEntity wagerEntity,
            List<WagerEnteredEventLounge> enteredLounges
    ) {
        Wager api = toApiModel(wagerEntity);

        List<WagerCardEntity> cardEntities = wagerCardRepo.findByWager_Id(wagerEntity.getId());

        List<WagerCard> cards = cardEntities.stream()
                .map(this::toApiWagerCard)
                .toList();

        api.setWagerCards(cards);
        api.setEnteredEventLounges(enteredLounges != null ? enteredLounges : List.of());

        return api;
    }

    private Wager toApiModel(WagerEntity w) {
        Wager api = new Wager();

        api.setId(w.getId());
        api.setDomainId(w.getDomainId());
        api.setEventId(w.getEventId());
        api.setUserId(w.getUserId());
        api.setName(w.getName());

        api.setStatus(
                w.getStatus() != null
                        ? ai.ozzu.api.generated.model.WagerStatus.valueOf(w.getStatus().name())
                        : null
        );

        api.setCustomizationStatus(
                w.getCustomizationStatus() != null
                        ? Wager.CustomizationStatusEnum.valueOf(w.getCustomizationStatus())
                        : null
        );

        api.setStakeTokens(w.getStakeTokens());
        api.setPayoutTokens(w.getPayoutTokens());
        api.setPoints(ThreadLocalRandom.current().nextInt(1000, 2001));
        api.setOutcome(w.getOutcome() != null ? w.getOutcome().name() : null);
        api.setIsCelebrity(w.isCelebrity());
        api.setCelebrityLabel(w.getCelebrityLabel());
        api.setNarrative(jsonStringToMap(w.getNarrative()));
        api.setTimeCreated(w.getCreatedAt());
        api.setTimeUpdated(w.getUpdatedAt());
        api.setInternalProperties(jsonStringToMap(w.getInternalProperties()));
        api.setIsDeleted(w.isDeleted());
        api.setDeletedAt(JsonNullable.of(w.getDeletedAt()));
        api.setCanceledAt(JsonNullable.of(w.getCanceledAt()));
        return api;
    }

    private WagerCard toApiWagerCard(WagerCardEntity wagerCardEntity) {
        WagerCard api = new WagerCard();

        api.setId(wagerCardEntity.getId());

        api.setWagerId(
                wagerCardEntity.getWager() != null
                        ? wagerCardEntity.getWager().getId()
                        : null
        );

        api.setWagerCardTypeId(
                wagerCardEntity.getWagerCardType() != null
                        ? wagerCardEntity.getWagerCardType().getId()
                        : null
        );

        api.setWagerCardStatus(resolveWagerCardStatus(wagerCardEntity));

        api.setCustomizationStatus(
                wagerCardEntity.getCustomizationStatus() != null
                        ? WagerCard.CustomizationStatusEnum.valueOf(wagerCardEntity.getCustomizationStatus())
                        : null
        );

        List<WagerCardBindingEntity> bindingEntities =
                wagerCardBindingRepo.findByWagerCard_Id(wagerCardEntity.getId());

        List<WagerCardBinding> bindings = bindingEntities.stream()
                .map(this::toApiWagerCardBinding)
                .toList();

        api.setBindings(bindings);
        api.setTimeCreated(wagerCardEntity.getCreatedAt());
        api.setTimeUpdated(wagerCardEntity.getUpdatedAt());
        api.setInternalProperties(jsonStringToMap(wagerCardEntity.getInternalProperties()));

        return api;
    }

    private WagerCardBinding toApiWagerCardBinding(WagerCardBindingEntity bindingEntity) {
        WagerCardBinding api = new WagerCardBinding();

        api.setId(bindingEntity.getId());

        api.setWagerCardId(
                bindingEntity.getWagerCard() != null
                        ? bindingEntity.getWagerCard().getId()
                        : null
        );

        api.setWagerCardTypeBindingId(
                bindingEntity.getWagerCardTypeBinding() != null
                        ? bindingEntity.getWagerCardTypeBinding().getId()
                        : null
        );

        api.setConceptTermId(resolveConceptTermId(bindingEntity));

        api.setScopedReferentId(
                bindingEntity.getScopedReferent() != null
                        ? bindingEntity.getScopedReferent().getId()
                        : null
        );

        api.setPlayerId(
                bindingEntity.getPlayer() != null
                        ? bindingEntity.getPlayer().getId()
                        : null
        );

        api.setTeamId(
                bindingEntity.getTeam() != null
                        ? bindingEntity.getTeam().getId()
                        : null
        );

        api.setBindingValueId(
                bindingEntity.getBindingValue() != null
                        ? bindingEntity.getBindingValue().getId()
                        : null
        );

        api.setValue(resolveBindingValue(bindingEntity));
        api.setEntityType(bindingEntity.getEntityType());
        api.setEntityLabel(bindingEntity.getEntityLabel());
        api.setPickPayload(bindingEntity.getPickPayload());

        if (bindingEntity.getLockedDecimalOdds() != null) {
            api.setLockedDecimalOdds(bindingEntity.getLockedDecimalOdds());
        }

        api.setLockedOddsSource(bindingEntity.getLockedOddsSource());
        api.setLockedAt(bindingEntity.getLockedAt());
        api.setTimeCreated(bindingEntity.getCreatedAt());
        api.setTimeUpdated(bindingEntity.getUpdatedAt());
        api.setInternalProperties(bindingEntity.getInternalProperties());

        return api;
    }

    private UUID resolveConceptTermId(WagerCardBindingEntity bindingEntity) {
        if (bindingEntity == null) {
            return null;
        }

        if (bindingEntity.getConceptTermId() != null) {
            return bindingEntity.getConceptTermId();
        }

        if (bindingEntity.getWagerCardTypeBinding() != null
                && bindingEntity.getWagerCardTypeBinding().getConceptTerm() != null) {
            return bindingEntity.getWagerCardTypeBinding().getConceptTerm().getId();
        }

        return null;
    }

    private String resolveWagerCardStatus(WagerCardEntity wagerCardEntity) {
        if (wagerCardEntity == null) {
            return CARD_STATUS_IN_PLAY;
        }

        if (wagerCardEntity.getStatus() != null && !wagerCardEntity.getStatus().isBlank()) {
            return wagerCardEntity.getStatus();
        }

        return CARD_STATUS_IN_PLAY;
    }

    private String resolveBindingValue(WagerCardBindingEntity bindingEntity) {
        if (bindingEntity == null) {
            return null;
        }

        if (bindingEntity.getValue() != null && !bindingEntity.getValue().isBlank()) {
            return bindingEntity.getValue();
        }

        if (bindingEntity.getBindingValue() != null
                && bindingEntity.getBindingValue().getName() != null) {
            return bindingEntity.getBindingValue().getName();
        }

        if (bindingEntity.getEntityLabel() != null && !bindingEntity.getEntityLabel().isBlank()) {
            return bindingEntity.getEntityLabel();
        }

        if (bindingEntity.getPickPayload() != null) {
            Object selectedValue = bindingEntity.getPickPayload().get("selectedValue");

            if (selectedValue != null) {
                return String.valueOf(selectedValue);
            }

            Object value = bindingEntity.getPickPayload().get("value");

            if (value != null) {
                return String.valueOf(value);
            }
        }

        return null;
    }

    private void lockOddsFromPayload(
            WagerCardBindingEntity binding,
            Map<String, Object> payload
    ) {
        BigDecimal decimalOdds = extractDecimal(
                payload,
                "lockedDecimalOdds",
                "decimalOdds",
                "oddsDecimal",
                "decimal_odds",
                "decimal"
        );

        String oddsSource = extractString(
                payload,
                "lockedOddsSource",
                "oddsSource",
                "odds_source",
                "source"
        );

        if (decimalOdds != null) {
            binding.setLockedDecimalOdds(decimalOdds);
            binding.setLockedOddsSource(oddsSource != null ? oddsSource : "payload");
            binding.setLockedAt(OffsetDateTime.now());
        }
    }

    private UUID currentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();

        if (auth == null || !auth.isAuthenticated()) {
            throw new MissingFieldException("Missing auth context");
        }

        Object principal = auth.getPrincipal();

        if (principal == null) {
            throw new MissingFieldException("Missing auth principal");
        }

        if (principal instanceof String s) {
            if (s.isBlank()) {
                throw new MissingFieldException("Missing userId in auth principal");
            }

            try {
                return UUID.fromString(s.trim());
            } catch (IllegalArgumentException e) {
                throw new BadRequestException("Invalid userId in auth principal");
            }
        }

        if (principal instanceof org.springframework.security.core.userdetails.UserDetails userDetails) {
            String username = userDetails.getUsername();

            try {
                return UUID.fromString(username);
            } catch (Exception e) {
                throw new BadRequestException("Invalid userId in auth principal");
            }
        }

        String name = auth.getName();

        if (name != null && !name.isBlank()) {
            try {
                return UUID.fromString(name.trim());
            } catch (IllegalArgumentException ignored) {
            }
        }

        throw new BadRequestException("Unable to resolve userId from auth context");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> toMap(Object payload) {
        if (payload == null) {
            return Collections.emptyMap();
        }

        if (payload instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }

        return objectMapper.convertValue(payload, Map.class);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> jsonStringToMap(String json) {
        if (json == null || json.isBlank()) {
            return Collections.emptyMap();
        }

        try {
            return objectMapper.readValue(json, Map.class);
        } catch (Exception ex) {
            log.warn("Failed to parse JSON string. Returning raw value. error={}", ex.toString());
            return Map.of("raw", json);
        }
    }

    private String mapToJsonString(Map<String, Object> map) {
        if (map == null || map.isEmpty()) {
            return "{}";
        }

        try {
            return objectMapper.writeValueAsString(map);
        } catch (Exception ex) {
            log.warn("Failed to serialize map to JSON string. error={}", ex.toString());
            return "{}";
        }
    }

    private BigDecimal extractDecimal(Map<String, Object> payload, String... keys) {
        if (payload == null) {
            return null;
        }

        for (String key : keys) {
            Object value = payload.get(key);

            if (value == null) {
                continue;
            }

            try {
                if (value instanceof Number number) {
                    return new BigDecimal(number.toString());
                }

                if (value instanceof String stringValue && !stringValue.isBlank()) {
                    return new BigDecimal(stringValue.trim());
                }
            } catch (Exception ignored) {
            }
        }

        return null;
    }

    private String extractString(Map<String, Object> payload, String... keys) {
        if (payload == null) {
            return null;
        }

        for (String key : keys) {
            Object value = payload.get(key);

            if (value == null) {
                continue;
            }

            String stringValue = value.toString();

            if (!stringValue.isBlank()) {
                return stringValue;
            }
        }

        return null;
    }

    public record PageResult<T>(
            List<T> items,
            String nextCursor,
            boolean hasMore
    ) {
    }

    private void syncWagerNotification(
            UUID userId,
            UUID domainId,
            UUID eventId,
            WagerEntity wager,
            EventEntity event
    ) {
        if (userId == null
                || domainId == null
                || eventId == null
                || wager == null
                || wager.getId() == null) {
            return;
        }

        String eventName = resolveEventDisplayName(event);

        if (CUSTOMIZATION_INCOMPLETE.equals(wager.getCustomizationStatus())) {
            userNotificationService.createIncompleteWagerNotification(
                    userId,
                    domainId,
                    eventId,
                    wager.getId(),
                    eventName
            );

            log.info(
                    "wager.notification.incomplete.created userId={} domainId={} eventId={} wagerId={}",
                    userId,
                    domainId,
                    eventId,
                    wager.getId()
            );

            return;
        }

        if (CUSTOMIZATION_COMPLETE.equals(wager.getCustomizationStatus())) {
            userNotificationService.actionIncompleteWagerNotification(
                    userId,
                    wager.getId()
            );

            log.info(
                    "wager.notification.incomplete.actioned userId={} domainId={} eventId={} wagerId={}",
                    userId,
                    domainId,
                    eventId,
                    wager.getId()
            );
        }
    }

    private String resolveEventDisplayName(EventEntity event) {
        if (event == null) {
            return "this event";
        }

        /*
         * Change this method depending on your EventEntity fields.
         *
         * If your EventEntity has getName(), keep this.
         * If it has getTitle(), getDisplayName(), or getEventName(), replace below.
         */
        try {
            Object name = event.getClass().getMethod("getName").invoke(event);

            if (name != null && !name.toString().isBlank()) {
                return name.toString();
            }
        } catch (Exception ignored) {
        }

        return "this event";
    }

    private WagerEntity getOwnedWagerForUpdate(UUID wagerId, UUID userId) {
        // Unlocked lookup to resolve the partition/event key.
        List<WagerEntity> matches = wagerRepo.findAllByWagerId(wagerId);
        if (matches.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Wager not found");
        }
        if (matches.size() != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ambiguous wager ID");
        }
        WagerEntity candidate = matches.get(0);
        if (!candidate.getUserId().equals(userId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not your wager");
        }
        // Consistent order: event -> wager -> ledger.
        eventRepo.lockById(candidate.getEventId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found"));
        WagerEntity locked = wagerRepo.lockByEventIdAndId(candidate.getEventId(), wagerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Wager not found"));
        if (!locked.getUserId().equals(userId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not your wager");
        }
        return locked;
    }

    private void refundOutstandingStake(WagerEntity wager) {
        if (wager.getStatus() == WagerStatus.PLACED) {
            tokenLedgerService.reconcileStakeTo(wager.getUserId(), wager.getDomainId(),
                    wager.getEventId(), wager.getId(), 0);
        }
    }

    @Transactional
    public void discardWager(UUID wagerId) {

        UUID userId = currentUserId();

        WagerEntity wager =
                getOwnedWagerForUpdate(wagerId, userId);

        // Idempotent repeated deletion.
        if (wager.isDeleted()) {
            return;
        }

        EventEntity event = eventRepo
                .findById(wager.getEventId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Event not found"
                ));

        if (event.getStatus() != EventStatus.SCHEDULED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Wager cannot be deleted after event starts"
            );
        }

        if (wager.getStatus() != WagerStatus.CREATED
                && wager.getStatus() != WagerStatus.PLACED
                && wager.getStatus() != WagerStatus.CANCELED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Wager status does not allow deletion"
            );
        }

        String beforeSnapshot = wagerEditAuditService.snapshot(wager.getEventId(), wager.getId());
        WagerStatus previousStatus = wager.getStatus();
        refundOutstandingStake(wager);

        OffsetDateTime now = OffsetDateTime.now();

        wager.setDeleted(true);
        wager.setDeletedAt(now);
        wager.setUpdatedAt(now);

        wagerRepo.saveAndFlush(wager);
        wagerEditAuditService.record(userId, wager, previousStatus, beforeSnapshot, "wager_discarded", null);
        userNotificationService.dismissIncompleteWagerNotification(userId, wager.getId());

        log.info(
                "wager.discard.success wagerId={} userId={} eventId={}",
                wagerId,
                userId,
                wager.getEventId()
        );
    }

    @Transactional
    public Wager cancelWager(UUID wagerId) {

        UUID userId = currentUserId();

        WagerEntity wager =
                getOwnedWagerForUpdate(wagerId, userId);

        if (wager.isDeleted()) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Wager not found"
            );
        }

        if (wager.getStatus() == WagerStatus.CANCELED) {
            return toApiModelWithCards(wager);
        }

        EventEntity event = eventRepo
                .findById(wager.getEventId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Event not found"
                ));

        if (event.getStatus() != EventStatus.SCHEDULED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Wager cannot be canceled after event starts"
            );
        }

        if ((wager.getStatus() != WagerStatus.CREATED
                && wager.getStatus() != WagerStatus.PLACED)
                || !WagerStatus.canTransition(wager.getStatus(), WagerStatus.CANCELED)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Invalid wager status transition"
            );
        }

        String beforeSnapshot = wagerEditAuditService.snapshot(wager.getEventId(), wager.getId());
        WagerStatus previousStatus = wager.getStatus();
        refundOutstandingStake(wager);

        OffsetDateTime now = OffsetDateTime.now();

        wager.setStatus(WagerStatus.CANCELED);
        wager.setCanceledAt(now);
        wager.setUpdatedAt(now);

        wager = wagerRepo.saveAndFlush(wager);
        wagerEditAuditService.record(userId, wager, previousStatus, beforeSnapshot, "wager_canceled", null);
        userNotificationService.dismissIncompleteWagerNotification(userId, wager.getId());

        log.info(
                "wager.cancel.success wagerId={} userId={} eventId={}",
                wagerId,
                userId,
                wager.getEventId()
        );

        return toApiModelWithCards(wager);
    }
}
