package com.smartkey.messaging.service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.cabin.service.CabinGateway;
import com.smartkey.messaging.config.MessagingProperties;
import com.smartkey.messaging.domain.EncryptedPayload;
import com.smartkey.messaging.domain.GuestMessageRepository;
import com.smartkey.messaging.domain.GuestReservationView;
import com.smartkey.owner.HouseGuideService;
import com.smartkey.reservation.domain.ReservationStatus;
import com.smartkey.reservation.domain.StayTimeKind;
import com.smartkey.reservation.domain.StayTimeRequest;
import com.smartkey.reservation.domain.StayTimeRequestStatus;
import com.smartkey.reservation.service.GuestCheckInService;
import com.smartkey.reservation.service.StayTimeRequestService;
import com.smartkey.reservation.service.GuestCancelledReservationEvent;
import com.smartkey.reservation.service.GuestLinkGateway;
import com.smartkey.reservation.service.ReservationGateway;
import com.smartkey.reservation.service.ReservationService;
import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.shared.error.NotFoundException;

@Service
public class GuestReservationLinkService implements GuestLinkGateway {

    private static final Logger log = LoggerFactory.getLogger(GuestReservationLinkService.class);

    private final GuestMessageRepository messages;
    private final MessagePayloadCipher cipher;
    private final MessagingProperties properties;
    private final Clock clock;
    private final CabinGateway cabins;
    private final ReservationGateway reservations;
    private final ReservationService reservationService;
    private final StayTimeRequestService stayTimeRequests;
    private final HouseGuideService houseGuide;
    private final GuestCheckInService checkIns;
    private final ApplicationEventPublisher events;
    private final SecureRandom random = new SecureRandom();

    public GuestReservationLinkService(GuestMessageRepository messages, MessagePayloadCipher cipher,
                                      MessagingProperties properties, Clock clock, CabinGateway cabins,
                                      ReservationGateway reservations, ReservationService reservationService,
                                      StayTimeRequestService stayTimeRequests, HouseGuideService houseGuide,
                                      GuestCheckInService checkIns, ApplicationEventPublisher events) {
        this.events = events;
        this.messages = messages;
        this.cipher = cipher;
        this.properties = properties;
        this.clock = clock;
        this.cabins = cabins;
        this.reservations = reservations;
        this.reservationService = reservationService;
        this.stayTimeRequests = stayTimeRequests;
        this.houseGuide = houseGuide;
        this.checkIns = checkIns;
    }

    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = MessagePayloadException.class)
    public String urlFor(UUID reservationId) {
        Instant now = clock.instant();
        var existing = messages.guestLink(reservationId).orElse(null);
        if (existing != null && existing.revokedAt() == null && existing.expiresAt().isAfter(now)
                && existing.ciphertext() != null) {
            String token = cipher.decrypt(context(reservationId), new EncryptedPayload(existing.encryptionKeyId(),
                    existing.nonce(), existing.ciphertext()), existing.expiresAt());
            return publicUrl(token);
        }
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        //valid until the retention period after check-out, like the message payloads
        Instant expiresAt = linkExpiresAt(reservationId, now);
        EncryptedPayload encrypted = cipher.encrypt(context(reservationId), token, expiresAt);
        messages.saveGuestLink(reservationId, hash(token), encrypted, expiresAt, now);
        return publicUrl(token);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = MessagePayloadException.class)
    public String guestUrlFor(UUID reservationId) {
        try {
            return urlFor(reservationId);
        } catch (MessagePayloadException ex) {
            log.warn("guest link could not be issued for reservation {}: {}", reservationId, ex.category());
            return null;
        }
    }

    @Transactional(readOnly = true)
    public GuestReservationView find(String token) {
        var link = messages.guestLinkByHash(hash(token)).orElse(null);
        if (link == null || link.revokedAt() != null || !link.expiresAt().isAfter(clock.instant())) return null;
        var data = messages.publicGuestReservationData(link.reservationId()).orElse(null);
        if (data == null || "CANCELLED".equals(data.reservationStatus())) return null;
        boolean cancellationAllowed = canCancel(data);
        ReservationStatus status = ReservationStatus.valueOf(data.reservationStatus());
        List<StayTimeRequest> stayRequests = stayTimeRequests.listForReservation(link.reservationId());
        return new GuestReservationView(data.guestName(), data.reservationStatus(), data.propertyName(), data.location(),
                data.cabinName(), data.checkIn(), data.checkOut(), data.guestCount(), data.paymentMethod(),
                data.paymentInstructions(), data.paymentStatus(), data.cancellationPolicyVersion(),
                data.cancellationPolicy(), cancellationAllowed, data.standardCheckInTime(), data.timezone(),
                properties.getCheckInInstructions(),
                canRequestStayTime(StayTimeKind.EARLY_CHECK_IN, status, data, stayRequests),
                canRequestStayTime(StayTimeKind.LATE_CHECK_OUT, status, data, stayRequests), stayRequests,
                data.houseRules(), guideFor(link.reservationId(), status), canCheckIn(data),
                checkIns.find(link.reservationId()), data.totalPrice(), amountPaid(data), amountDue(data),
                data.priceCurrency());
    }

    //no amounts while the owner has not set a price
    private static BigDecimal amountPaid(com.smartkey.messaging.domain.PublicGuestReservationData data) {
        return data.totalPrice() == null ? null : data.paidAmount().max(BigDecimal.ZERO);
    }

    private static BigDecimal amountDue(com.smartkey.messaging.domain.PublicGuestReservationData data) {
        return data.totalPrice() == null ? null : data.totalPrice().subtract(data.paidAmount()).max(BigDecimal.ZERO);
    }

    //the house guide is only for guests with a confirmed stay, never for a request that waits for the owner
    private List<HouseGuideService.GuestSection> guideFor(UUID reservationId, ReservationStatus status) {
        if (status != ReservationStatus.CONFIRMED && status != ReservationStatus.CHECKED_IN
                && status != ReservationStatus.OVERDUE) {
            return List.of();
        }
        return houseGuide.forGuest(reservations.cabinId(reservationId));
    }

    private boolean canCheckIn(com.smartkey.messaging.domain.PublicGuestReservationData data) {
        return ReservationStatus.CONFIRMED.name().equals(data.reservationStatus())
                && data.checkOut().isAfter(clock.instant());
    }

    //a guest can send one request of each kind at a time
    private boolean canRequestStayTime(StayTimeKind kind, ReservationStatus status,
                                       com.smartkey.messaging.domain.PublicGuestReservationData data,
                                       List<StayTimeRequest> existing) {
        boolean pending = existing.stream()
                .anyMatch(r -> r.kind() == kind && r.status() == StayTimeRequestStatus.PENDING);
        return !pending && StayTimeRequestService.canRequest(kind, status, data.checkIn(), data.checkOut(),
                clock.instant());
    }

    @Transactional
    public StayTimeRequest requestStayTime(String token, StayTimeKind kind, LocalTime time, String note) {
        var link = activeLink(hash(token));
        if (link == null) throw new NotFoundException("reservation not found");
        return stayTimeRequests.createForGuest(link.reservationId(), kind, time, note);
    }

    @Transactional
    public GuestCheckInService.GuestCheckIn checkIn(String token, LocalTime arrival, String vehiclePlate) {
        var link = activeLink(hash(token));
        if (link == null) throw new NotFoundException("reservation not found");
        var data = messages.publicGuestReservationData(link.reservationId())
                .orElseThrow(() -> new NotFoundException("reservation not found"));
        if (!canCheckIn(data)) throw new BusinessRuleException("online check-in is not possible for this reservation");
        return checkIns.submit(link.reservationId(), arrival, vehiclePlate, clock.instant());
    }

    @Transactional
    public void cancel(String token) {
        String tokenHash = hash(token);
        var link = activeLink(tokenHash);
        if (link == null) throw new NotFoundException("reservation not found");
        UUID reservationId = link.reservationId();
        UUID cabinId = reservations.cabinId(reservationId);
        cabins.lockForUpdate(cabinId);
        reservations.viewForMessagingForUpdate(reservationId);
        link = activeLink(tokenHash);
        if (link == null || !link.reservationId().equals(reservationId)) {
            throw new NotFoundException("reservation not found");
        }
        var data = messages.publicGuestReservationData(reservationId)
                .orElseThrow(() -> new NotFoundException("reservation not found"));
        if (!canCancel(data)) throw new BusinessRuleException("reservation can no longer be cancelled online");
        reservationService.cancel(reservationId);
        events.publishEvent(new GuestCancelledReservationEvent(reservationId));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void revoke(UUID reservationId) {
        messages.revokeGuestLink(reservationId, clock.instant());
    }

    //a stay with a later check-out keeps the same link, valid until the retention period after the new check-out
    @Transactional(propagation = Propagation.MANDATORY)
    public void extendExpiry(UUID reservationId) {
        messages.extendGuestLink(reservationId, linkExpiresAt(reservationId, clock.instant()));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public int clearExpired() {
        return messages.clearExpiredGuestLinks(clock.instant());
    }

    private Instant linkExpiresAt(UUID reservationId, Instant now) {
        Instant checkOut = messages.reservationData(reservationId).map(data -> data.checkOut()).orElse(now);
        return (checkOut.isAfter(now) ? checkOut : now).plus(properties.getGuestLinkRetention());
    }

    private String publicUrl(String token) {
        return properties.getPublicBaseUrl().replaceAll("/$", "") + "/reservations/" + token;
    }

    private static String context(UUID reservationId) {
        return "guest-link:" + reservationId;
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private GuestMessageRepository.GuestLinkRecord activeLink(String tokenHash) {
        var link = messages.guestLinkByHash(tokenHash).orElse(null);
        if (link == null || link.revokedAt() != null || !link.expiresAt().isAfter(clock.instant())) return null;
        return link;
    }

    private boolean canCancel(com.smartkey.messaging.domain.PublicGuestReservationData data) {
        if (!Boolean.TRUE.equals(data.guestCancellationEnabled()) || data.cancellationDeadlineHours() == null) {
            return false;
        }
        if (!ReservationStatus.PENDING.name().equals(data.reservationStatus())
                && !ReservationStatus.CONFIRMED.name().equals(data.reservationStatus())) return false;
        Instant deadline = data.checkIn().minusSeconds(data.cancellationDeadlineHours() * 3600L);
        return !clock.instant().isAfter(deadline);
    }
}
