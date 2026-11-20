package com.smartkey.privacy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.messaging.domain.GuestMessageRepository;
import com.smartkey.owner.OwnerAuditService;
import com.smartkey.reservation.domain.Reservation;
import com.smartkey.reservation.domain.ReservationRepository;
import com.smartkey.shared.error.NotFoundException;

//removes the guest data of a finished reservation and keeps dates, money and status for the reports
@Service
public class GuestAnonymizationService {

    static final String NOTIFICATION_TEXT = "Datele oaspetelui au fost anonimizate.";

    private final ReservationRepository reservations;
    private final GuestMessageRepository messages;
    private final OwnerAuditService audit;
    private final JdbcTemplate jdbc;
    private final PrivacyProperties properties;
    private final Clock clock;

    public GuestAnonymizationService(ReservationRepository reservations, GuestMessageRepository messages,
                                     OwnerAuditService audit, JdbcTemplate jdbc, PrivacyProperties properties,
                                     Clock clock) {
        this.reservations = reservations;
        this.messages = messages;
        this.audit = audit;
        this.jdbc = jdbc;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<UUID> findDue(int batchSize) {
        return reservations.findDueForAnonymization(retentionThreshold(), batchSize);
    }

    //the owner asks for it, so the retention period does not apply; a reservation of another owner is a 404
    @Transactional
    public Reservation anonymizeForOwner(UUID reservationId, UUID ownerId) {
        Reservation reservation = reservations.findOwnedByIdForUpdate(reservationId, ownerId)
                .orElseThrow(() -> new NotFoundException("reservation not found"));
        anonymize(reservation, ownerId, "OWNER");
        return reservation;
    }

    //the job checks again under the lock, the reservation may have changed since the query
    @Transactional
    public boolean anonymizeRetained(UUID reservationId) {
        Reservation reservation = reservations.findByIdForUpdate(reservationId).orElse(null);
        if (reservation == null || reservation.isAnonymized()
                || !reservation.getCheckOutAt().isBefore(retentionThreshold())) {
            return false;
        }
        UUID ownerId = reservations.findOwnerIdByReservation(reservationId).orElseThrow();
        anonymize(reservation, ownerId, "RETENTION");
        return true;
    }

    private Instant retentionThreshold() {
        return clock.instant().minus(Duration.ofDays(properties.guestRetentionDays()));
    }

    private void anonymize(Reservation reservation, UUID ownerId, String trigger) {
        if (reservation.isAnonymized()) {
            return;
        }
        UUID id = reservation.getId();
        Instant now = clock.instant();
        reservation.anonymize(now);
        messages.cancelAllUnsent(id);
        messages.revokeGuestLink(id, now);
        jdbc.update("update guest_messages set recipient_email = ? where reservation_id = ?",
                Reservation.ANONYMIZED_EMAIL, id);
        jdbc.update("update stay_time_requests set guest_note = null where reservation_id = ?", id);
        jdbc.update("delete from reservation_checkins where reservation_id = ?", id);
        jdbc.update("update security_deposits set owner_note = null where reservation_id = ?", id);
        jdbc.update("update owner_notifications set body = ? where entity_type = 'RESERVATION' and entity_id = ?",
                NOTIFICATION_TEXT, id);
        audit.record(ownerId, "RESERVATION_ANONYMIZED", "RESERVATION", id, "trigger=" + trigger);
    }
}
