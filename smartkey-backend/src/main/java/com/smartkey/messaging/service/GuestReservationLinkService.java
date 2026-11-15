package com.smartkey.messaging.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.messaging.config.MessagingProperties;
import com.smartkey.messaging.domain.EncryptedPayload;
import com.smartkey.messaging.domain.GuestMessageRepository;
import com.smartkey.messaging.domain.GuestReservationView;

@Service
public class GuestReservationLinkService {

    private final GuestMessageRepository messages;
    private final MessagePayloadCipher cipher;
    private final MessagingProperties properties;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public GuestReservationLinkService(GuestMessageRepository messages, MessagePayloadCipher cipher,
                                      MessagingProperties properties, Clock clock) {
        this.messages = messages;
        this.cipher = cipher;
        this.properties = properties;
        this.clock = clock;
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
        Instant expiresAt = now.plus(properties.getGuestLinkRetention());
        EncryptedPayload encrypted = cipher.encrypt(context(reservationId), token, expiresAt);
        messages.saveGuestLink(reservationId, hash(token), encrypted, expiresAt, now);
        return publicUrl(token);
    }

    @Transactional(readOnly = true)
    public GuestReservationView find(String token) {
        var link = messages.guestLinkByHash(hash(token)).orElse(null);
        if (link == null || link.revokedAt() != null || !link.expiresAt().isAfter(clock.instant())) return null;
        var data = messages.reservationData(link.reservationId()).orElse(null);
        if (data == null || "CANCELLED".equals(data.status())) return null;
        return new GuestReservationView(data.guestName(), data.cabinName(), data.checkIn(), data.checkOut(),
                data.guestCount());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void revoke(UUID reservationId) {
        messages.revokeGuestLink(reservationId, clock.instant());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public int clearExpired() {
        return messages.clearExpiredGuestLinks(clock.instant());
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
}
