package com.smartkey.access.service;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.access.domain.AccessAttempt;
import com.smartkey.access.domain.AccessAttemptRepository;
import com.smartkey.access.domain.StaffCard;
import com.smartkey.access.domain.StaffCardDecision;
import com.smartkey.access.domain.StaffCardRepository;
import com.smartkey.cabin.service.CabinGateway;
import com.smartkey.owner.OwnerAuditService;
import com.smartkey.shared.error.ConflictException;
import com.smartkey.shared.error.NotFoundException;

//rfid cards of the staff: the owner manages them, the box asks for a decision on every tap
//the uid is never stored, logged or audited, only its hmac is kept
@Service
public class StaffCardService {

    private static final String CARD_TAKEN = "a card with this uid is already registered";

    private final StaffCardRepository cards;
    private final AccessAttemptRepository attempts;
    private final CardUidHasher uidHasher;
    private final CabinGateway cabins;
    private final OwnerAuditService audit;
    private final Clock clock;

    public StaffCardService(StaffCardRepository cards, AccessAttemptRepository attempts, CardUidHasher uidHasher,
                            CabinGateway cabins, OwnerAuditService audit, Clock clock) {
        this.cards = cards;
        this.attempts = attempts;
        this.uidHasher = uidHasher;
        this.cabins = cabins;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public StaffCard create(UUID ownerId, String label, String uid, List<UUID> cabinIds) {
        String hmac = uidHasher.hash(uid);
        Set<UUID> ownedCabins = requireOwnedCabins(ownerId, cabinIds);
        if (cards.existsByUidHmacAndRevokedAtIsNull(hmac)) {
            throw new ConflictException(CARD_TAKEN);
        }
        StaffCard card;
        try {
            //the unique index decides when two owners register the same uid at the same moment
            card = cards.saveAndFlush(new StaffCard(ownerId, label.trim(), hmac, ownedCabins, clock.instant()));
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException(CARD_TAKEN);
        }
        audit.record(ownerId, "STAFF_CARD_CREATED", "STAFF_CARD", card.getId(), "cabins=" + ownedCabins.size());
        return card;
    }

    @Transactional(readOnly = true)
    public List<StaffCard> list(UUID ownerId) {
        return cards.findByOwnerIdOrderByCreatedAtDesc(ownerId);
    }

    @Transactional
    public StaffCard update(UUID ownerId, UUID cardId, String label, List<UUID> cabinIds) {
        StaffCard card = requireOwned(ownerId, cardId);
        if (card.isRevoked()) {
            throw new ConflictException("the card is revoked");
        }
        Set<UUID> ownedCabins = requireOwnedCabins(ownerId, cabinIds);
        card.update(label.trim(), ownedCabins);
        audit.record(ownerId, "STAFF_CARD_UPDATED", "STAFF_CARD", card.getId(), "cabins=" + ownedCabins.size());
        return card;
    }

    //a revoked card is refused at the next tap because the decision is taken here on every tap
    @Transactional
    public void revoke(UUID ownerId, UUID cardId) {
        StaffCard card = requireOwned(ownerId, cardId);
        if (card.revoke(clock.instant())) {
            audit.record(ownerId, "STAFF_CARD_REVOKED", "STAFF_CARD", card.getId(), null);
        }
    }

    //a card is accepted when it is live and the cabin of the slot is in its list, every other case is a refusal
    @Transactional
    public StaffCardDecision verify(UUID cabinId, String uid) {
        //same rule as a guest code: a deactivated cabin does not open
        cabins.lockActive(cabinId);
        String hmac;
        try {
            hmac = uidHasher.hash(uid);
        } catch (IllegalArgumentException ex) {
            return StaffCardDecision.denied();
        }
        Instant now = clock.instant();
        return cards.findByUidHmacAndRevokedAtIsNull(hmac)
                .filter(card -> card.opensCabin(cabinId))
                .map(card -> {
                    card.markUsed(now);
                    attempts.save(AccessAttempt.staffCardGranted(cabinId, card.getId(), now));
                    return StaffCardDecision.granted(card.getId());
                })
                .orElseGet(StaffCardDecision::denied);
    }

    //a cabin of another owner looks like a cabin that does not exist
    private Set<UUID> requireOwnedCabins(UUID ownerId, List<UUID> cabinIds) {
        Set<UUID> unique = new LinkedHashSet<>(cabinIds);
        unique.forEach(cabinId -> cabins.requireOwnedBy(cabinId, ownerId));
        return unique;
    }

    private StaffCard requireOwned(UUID ownerId, UUID cardId) {
        return cards.findByIdAndOwnerIdForUpdate(cardId, ownerId)
                .orElseThrow(() -> new NotFoundException("staff card not found: " + cardId));
    }
}
