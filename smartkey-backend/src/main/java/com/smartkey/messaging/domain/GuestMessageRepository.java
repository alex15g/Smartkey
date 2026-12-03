package com.smartkey.messaging.domain;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class GuestMessageRepository {

    private final JdbcTemplate jdbc;

    public GuestMessageRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<ReservationMessageData> reservationData(UUID reservationId) {
        List<ReservationMessageData> result = jdbc.query("""
                select r.id, r.cabin_id, p.owner_id, r.guest_name, r.guest_email, r.guest_count,
                       c.name as cabin_name, r.check_in_at, r.check_out_at, r.status, p.timezone
                from reservations r
                join cabins c on c.id = r.cabin_id
                join properties p on p.id = c.property_id
                where r.id = ?
                """, (rs, row) -> new ReservationMessageData(rs.getObject("id", UUID.class),
                rs.getObject("cabin_id", UUID.class), rs.getObject("owner_id", UUID.class), rs.getString("guest_name"),
                rs.getString("guest_email"), rs.getInt("guest_count"), rs.getString("cabin_name"),
                rs.getTimestamp("check_in_at").toInstant(), rs.getTimestamp("check_out_at").toInstant(),
                rs.getString("status"), rs.getString("timezone")), reservationId);
        return result.stream().findFirst();
    }

    public String totalPriceText(UUID reservationId) {
        return jdbc.query("select total_price, price_currency from reservations where id = ?",
                (rs, row) -> moneyText(rs.getBigDecimal("total_price"), rs.getString("price_currency")),
                reservationId).stream().findFirst().orElse("-");
    }

    //open deposits and balances that are due within the lead time and have no reminder yet
    public List<PaymentReminderCandidate> findPaymentReminderCandidates(Instant dueBefore, int limit) {
        return jdbc.query("""
                select * from (
                    select r.id, r.cabin_id, p.owner_id, r.guest_name, r.guest_email, r.guest_count,
                           c.name as cabin_name, r.check_in_at, r.check_out_at, r.status,
                           r.total_price, r.price_currency, t.revision, t.due_at, p.timezone,
                           t.target - coalesce((select sum(pay.amount) from reservation_payments pay
                                                where pay.reservation_id = r.id), 0)
                                    + coalesce((select sum(rf.amount) from reservation_refunds rf
                                                where rf.reservation_id = r.id), 0) as amount_due
                    from reservations r
                    join cabins c on c.id = r.cabin_id
                    join properties p on p.id = c.property_id
                    cross join lateral (values
                        (0, r.deposit_due_at, r.deposit_amount,
                         r.payment_status in ('NOT_RECORDED', 'PENDING', 'PARTIAL')),
                        (1, r.balance_due_at, r.total_price, r.payment_status <> 'PAID')
                    ) as t(revision, due_at, target, is_open)
                    where r.status in ('CONFIRMED', 'CHECKED_IN') and r.total_price is not null
                      and t.is_open and t.due_at is not null and t.due_at <= ? and t.target > 0
                      and not exists (select 1 from guest_messages gm where gm.reservation_id = r.id
                                      and gm.message_type = 'D7_PAYMENT_REMINDER' and gm.revision = t.revision)
                ) due
                where amount_due > 0
                order by due_at, id, revision
                limit ?
                """, (rs, row) -> new PaymentReminderCandidate(new ReservationMessageData(
                rs.getObject("id", UUID.class), rs.getObject("cabin_id", UUID.class),
                rs.getObject("owner_id", UUID.class), rs.getString("guest_name"), rs.getString("guest_email"),
                rs.getInt("guest_count"), rs.getString("cabin_name"), rs.getTimestamp("check_in_at").toInstant(),
                rs.getTimestamp("check_out_at").toInstant(), rs.getString("status"), rs.getString("timezone")),
                rs.getInt("revision"), rs.getTimestamp("due_at").toInstant(),
                moneyText(rs.getBigDecimal("amount_due"), rs.getString("price_currency")),
                moneyText(rs.getBigDecimal("total_price"), rs.getString("price_currency"))),
                Timestamp.from(dueBefore), limit);
    }

    private static String moneyText(java.math.BigDecimal amount, String currency) {
        return amount == null ? "-" : amount.toPlainString() + " " + currency;
    }

    public Optional<PublicGuestReservationData> publicGuestReservationData(UUID reservationId) {
        List<PublicGuestReservationData> rows = jdbc.query("""
                select r.id, r.status, r.guest_name, p.name as property_name, p.location, c.name as cabin_name,
                       r.check_in_at, r.check_out_at, r.guest_count, r.payment_method,
                       r.payment_instructions_snapshot, r.payment_status, r.accepted_cancellation_version,
                       r.accepted_cancellation_snapshot, r.accepted_guest_cancellation_enabled,
                       r.accepted_cancellation_deadline_hours, p.check_in_time, p.timezone, c.house_rules,
                       r.total_price, r.price_currency,
                       coalesce((select sum(pay.amount) from reservation_payments pay
                                 where pay.reservation_id = r.id), 0)
                         - coalesce((select sum(rf.amount) from reservation_refunds rf
                                     where rf.reservation_id = r.id), 0) as paid_amount
                from reservations r
                join cabins c on c.id = r.cabin_id
                join properties p on p.id = c.property_id
                where r.id = ?
                """, (rs, row) -> new PublicGuestReservationData(rs.getObject("id", UUID.class),
                rs.getString("status"), rs.getString("guest_name"), rs.getString("property_name"),
                rs.getString("location"),
                rs.getString("cabin_name"), rs.getTimestamp("check_in_at").toInstant(),
                rs.getTimestamp("check_out_at").toInstant(), rs.getInt("guest_count"),
                rs.getString("payment_method"), rs.getString("payment_instructions_snapshot"),
                rs.getString("payment_status"), rs.getString("accepted_cancellation_version"),
                rs.getString("accepted_cancellation_snapshot"),
                (Boolean) rs.getObject("accepted_guest_cancellation_enabled"),
                (Integer) rs.getObject("accepted_cancellation_deadline_hours"),
                rs.getTime("check_in_time").toLocalTime(), rs.getString("timezone"),
                rs.getString("house_rules"), rs.getBigDecimal("total_price"), rs.getBigDecimal("paid_amount"),
                rs.getString("price_currency")), reservationId);
        return rows.stream().findFirst();
    }

    public Optional<GuestLinkRecord> guestLink(UUID reservationId) {
        List<GuestLinkRecord> rows = jdbc.query("""
                select token_hash, encryption_key_id, nonce, token_ciphertext, expires_at, revoked_at
                from reservation_guest_links where reservation_id = ?
                """, (rs, row) -> new GuestLinkRecord(rs.getString("token_hash"),
                rs.getString("encryption_key_id"), rs.getBytes("nonce"), rs.getBytes("token_ciphertext"),
                rs.getTimestamp("expires_at").toInstant(), instant(rs.getTimestamp("revoked_at"))), reservationId);
        return rows.stream().findFirst();
    }

    public void saveGuestLink(UUID reservationId, String tokenHash, EncryptedPayload payload, Instant expiresAt,
                              Instant now) {
        jdbc.update("""
                insert into reservation_guest_links (reservation_id, token_hash, encryption_key_id, nonce,
                    token_ciphertext, expires_at, created_at)
                values (?, ?, ?, ?, ?, ?, ?)
                on conflict (reservation_id) do update set token_hash = excluded.token_hash,
                    encryption_key_id = excluded.encryption_key_id, nonce = excluded.nonce,
                    token_ciphertext = excluded.token_ciphertext, expires_at = excluded.expires_at,
                    revoked_at = null, created_at = excluded.created_at
                """, reservationId, tokenHash, payload.keyId(), payload.nonce(), payload.ciphertext(),
                Timestamp.from(expiresAt), Timestamp.from(now));
    }

    public Optional<GuestLinkRecord> guestLinkByHash(String tokenHash) {
        List<GuestLinkRecord> rows = jdbc.query("""
                select reservation_id, token_hash, encryption_key_id, nonce, token_ciphertext, expires_at, revoked_at
                from reservation_guest_links where token_hash = ?
                """, (rs, row) -> new GuestLinkRecord(rs.getObject("reservation_id", UUID.class),
                rs.getString("token_hash"), rs.getString("encryption_key_id"), rs.getBytes("nonce"),
                rs.getBytes("token_ciphertext"), rs.getTimestamp("expires_at").toInstant(),
                instant(rs.getTimestamp("revoked_at"))), tokenHash);
        return rows.stream().findFirst();
    }

    //the expiry is not part of the encrypted token, so a later stay end only moves the date
    public void extendGuestLink(UUID reservationId, Instant expiresAt) {
        jdbc.update("update reservation_guest_links set expires_at = ? where reservation_id = ? "
                + "and revoked_at is null and expires_at < ?", Timestamp.from(expiresAt), reservationId,
                Timestamp.from(expiresAt));
    }

    public void revokeGuestLink(UUID reservationId, Instant now) {
        jdbc.update("update reservation_guest_links set revoked_at = ?, encryption_key_id = null, nonce = null, "
                + "token_ciphertext = null where reservation_id = ? and revoked_at is null",
                Timestamp.from(now), reservationId);
    }

    public int clearExpiredGuestLinks(Instant now) {
        return jdbc.update("update reservation_guest_links set encryption_key_id = null, nonce = null, "
                + "token_ciphertext = null where expires_at <= ? and token_ciphertext is not null",
                Timestamp.from(now));
    }

    public boolean insert(UUID id, UUID reservationId, UUID ownerId, MessageType type, String email, int revision,
                          MessageStatus status, Instant scheduledAt, Instant now, Instant payloadExpiresAt,
                          boolean codesPrepared, String keyId, byte[] nonce, byte[] encryptedPayload,
                          String lastError) {
        return jdbc.update("""
                insert into guest_messages (id, reservation_id, owner_id, message_type, recipient_email, revision,
                    status, scheduled_at, next_attempt_at, attempts, codes_prepared, encryption_key_id, nonce,
                    encrypted_payload, payload_expires_at, created_at, last_error)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, ?, ?, ?, ?)
                on conflict (reservation_id, message_type, revision) do nothing
                """, id, reservationId, ownerId, type.name(), email, revision, status.name(),
                Timestamp.from(scheduledAt), Timestamp.from(scheduledAt), codesPrepared, keyId, nonce,
                encryptedPayload, Timestamp.from(payloadExpiresAt), Timestamp.from(now), lastError) == 1;
    }

    public Optional<GuestMessageRecord> findById(UUID id) {
        List<GuestMessageRecord> rows = jdbc.query("""
                select * from guest_messages where id = ?
                """, (rs, row) -> map(rs), id);
        return rows.stream().findFirst();
    }

    public Optional<GuestMessageRecord> findByIdForUpdate(UUID id) {
        List<GuestMessageRecord> rows = jdbc.query("""
                select * from guest_messages where id = ? for update
                """, (rs, row) -> map(rs), id);
        return rows.stream().findFirst();
    }

    public Optional<GuestMessageRecord> findLatestForReservationAndType(UUID reservationId, MessageType type) {
        List<GuestMessageRecord> rows = jdbc.query("""
                select * from guest_messages where reservation_id = ? and message_type = ?
                order by revision desc limit 1
                """, (rs, row) -> map(rs), reservationId, type.name());
        return rows.stream().findFirst();
    }

    public boolean hasSentMessage(UUID reservationId, MessageType type) {
        Boolean sent = jdbc.queryForObject("select exists(select 1 from guest_messages gm "
                + "where reservation_id = ? and message_type = ? and status = 'SENT' "
                + "and revision = (select max(revision) from guest_messages "
                + "where reservation_id = gm.reservation_id and message_type = gm.message_type))",
                Boolean.class, reservationId, type.name());
        return Boolean.TRUE.equals(sent);
    }

    public int nextRevision(UUID reservationId, MessageType type) {
        Integer revision = jdbc.queryForObject("""
                select coalesce(max(revision) + 1, 0) from guest_messages
                where reservation_id = ? and message_type = ?
                """, Integer.class, reservationId, type.name());
        return revision == null ? 0 : revision;
    }

    public void storePayload(UUID id, boolean codesPrepared, String keyId, byte[] nonce,
                             byte[] ciphertext, Instant expiresAt) {
        jdbc.update("""
                update guest_messages set codes_prepared = ?, encryption_key_id = ?, nonce = ?,
                    encrypted_payload = ?, payload_expires_at = ? where id = ?
                """, codesPrepared, keyId, nonce, ciphertext, Timestamp.from(expiresAt), id);
    }

    public int cancelUnsent(UUID reservationId, MessageType type, Instant now) {
        return jdbc.update("""
                update guest_messages set status = 'CANCELLED', last_error = 'RESERVATION_CHANGED',
                    encryption_key_id = null, nonce = null, encrypted_payload = null, payload_expires_at = null
                where reservation_id = ? and message_type = ?
                  and status in ('SCHEDULED', 'PENDING', 'RETRYING', 'PROCESSING')
                """, reservationId, type.name());
    }

    //only messages that wait for their time can move, one that is being sent keeps its time
    public int rescheduleUnsent(UUID id, Instant scheduledAt, MessageStatus status) {
        return jdbc.update("update guest_messages set scheduled_at = ?, next_attempt_at = ?, status = ? "
                + "where id = ? and status in ('SCHEDULED', 'PENDING')", Timestamp.from(scheduledAt),
                Timestamp.from(scheduledAt), status.name(), id);
    }

    public int cancelAllUnsent(UUID reservationId) {
        return jdbc.update("""
                update guest_messages set status = 'CANCELLED', last_error = 'RESERVATION_CANCELLED',
                    encryption_key_id = null, nonce = null, encrypted_payload = null, payload_expires_at = null
                where reservation_id = ? and status in ('SCHEDULED', 'PENDING', 'RETRYING', 'PROCESSING')
                """, reservationId);
    }

    public List<UUID> lockDue(Instant now, Instant leaseBefore, int maxAttempts, int limit) {
        return jdbc.query("""
                select id from guest_messages
                where ((status in ('SCHEDULED', 'PENDING', 'RETRYING') and scheduled_at <= ? and next_attempt_at <= ?)
                    or (status = 'PROCESSING' and processing_started_at <= ?))
                  and attempts < ?
                  and (payload_expires_at is null or payload_expires_at > ?)
                order by scheduled_at, created_at
                limit ? for update skip locked
                """, (rs, row) -> rs.getObject("id", UUID.class), Timestamp.from(now), Timestamp.from(now),
                Timestamp.from(leaseBefore), maxAttempts, Timestamp.from(now), limit);
    }

    public void claim(UUID id, Instant now) {
        jdbc.update("""
                update guest_messages set status = 'PROCESSING', processing_started_at = ?, attempts = attempts + 1
                where id = ?
                """, Timestamp.from(now), id);
    }

    public void deferUntil(UUID id, Instant nextAttemptAt) {
        jdbc.update("""
                update guest_messages set status = 'RETRYING', next_attempt_at = ?,
                    processing_started_at = null, attempts = greatest(attempts - 1, 0)
                where id = ? and status = 'PROCESSING'
                """, Timestamp.from(nextAttemptAt), id);
    }

    public void failBeforeDelivery(UUID id, String category) {
        jdbc.update("""
                update guest_messages set status = 'FAILED', last_error = ?, processing_started_at = null,
                    attempts = greatest(attempts - 1, 0), encryption_key_id = null, nonce = null,
                    encrypted_payload = null, payload_expires_at = null
                where id = ? and status = 'PROCESSING'
                """, category, id);
    }

    public List<FailedMessage> failExpiredOrExhausted(Instant now, Instant leaseBefore, int maxAttempts) {
        return jdbc.query("""
                update guest_messages set status = 'FAILED', last_error = case
                    when attempts >= ? then 'RETRY_LIMIT_REACHED' else 'MESSAGE_EXPIRED' end,
                    encryption_key_id = null, nonce = null, encrypted_payload = null, payload_expires_at = null
                where status in ('SCHEDULED', 'PENDING', 'RETRYING', 'PROCESSING')
                  and (attempts >= ? or (payload_expires_at is not null and payload_expires_at <= ?))
                  and (status <> 'PROCESSING' or processing_started_at <= ?)
                returning id, owner_id, reservation_id, message_type, last_error
                """, (rs, row) -> new FailedMessage(rs.getObject("id", UUID.class),
                rs.getObject("owner_id", UUID.class), rs.getObject("reservation_id", UUID.class),
                MessageType.valueOf(rs.getString("message_type")), rs.getString("last_error")),
                maxAttempts, maxAttempts, Timestamp.from(now), Timestamp.from(leaseBefore));
    }

    public void markSent(UUID id, Instant now) {
        jdbc.update("""
                update guest_messages set status = 'SENT', sent_at = ?, processing_started_at = null,
                    last_error = null, encryption_key_id = null, nonce = null, encrypted_payload = null,
                    payload_expires_at = null where id = ? and status = 'PROCESSING'
                """, Timestamp.from(now), id);
    }

    public void cancelById(UUID id, String category) {
        jdbc.update("""
                update guest_messages set status = 'CANCELLED', processing_started_at = null, last_error = ?,
                    encryption_key_id = null, nonce = null, encrypted_payload = null, payload_expires_at = null
                where id = ? and status = 'PROCESSING'
                """, category, id);
    }

    public void markFailure(UUID id, Instant now, String category, boolean retry, Instant retryAt) {
        jdbc.update("""
                update guest_messages set status = ?, next_attempt_at = ?, processing_started_at = null,
                    last_error = ?, encryption_key_id = case when ? then encryption_key_id else null end,
                    nonce = case when ? then nonce else null end,
                    encrypted_payload = case when ? then encrypted_payload else null end,
                    payload_expires_at = case when ? then payload_expires_at else null end
                where id = ? and status = 'PROCESSING'
                """, retry ? MessageStatus.RETRYING.name() : MessageStatus.FAILED.name(),
                Timestamp.from(retryAt), category, retry, retry, retry, retry, id);
    }

    public List<GuestMessageView> findForOwner(UUID ownerId, Instant beforeAt, UUID beforeId, int limit) {
        if (beforeAt == null) {
            return jdbc.query("""
                    select id, reservation_id, message_type, recipient_email, status, scheduled_at, sent_at,
                           attempts, last_error, created_at
                    from guest_messages where owner_id = ?
                    order by created_at desc, id desc limit ?
                    """, GuestMessageRepository::mapView, ownerId, limit);
        }
        return jdbc.query("""
                select id, reservation_id, message_type, recipient_email, status, scheduled_at, sent_at,
                       attempts, last_error, created_at
                from guest_messages where owner_id = ? and (created_at, id) < (?, ?)
                order by created_at desc, id desc limit ?
                """, GuestMessageRepository::mapView, ownerId, Timestamp.from(beforeAt), beforeId, limit);
    }

    public Optional<GuestMessageView> findForOwner(UUID id, UUID ownerId) {
        List<GuestMessageView> rows = jdbc.query("""
                select id, reservation_id, message_type, recipient_email, status, scheduled_at, sent_at,
                       attempts, last_error, created_at
                from guest_messages where id = ? and owner_id = ?
                """, GuestMessageRepository::mapView, id, ownerId);
        return rows.stream().findFirst();
    }

    public boolean cancelForOwner(UUID id, UUID ownerId) {
        return jdbc.update("""
                update guest_messages set status = 'CANCELLED', last_error = 'CANCELLED_BY_OWNER',
                    encryption_key_id = null, nonce = null, encrypted_payload = null, payload_expires_at = null
                where id = ? and owner_id = ? and status in ('SCHEDULED', 'PENDING', 'RETRYING')
                """, id, ownerId) == 1;
    }

    private GuestMessageRecord map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new GuestMessageRecord(rs.getObject("id", UUID.class), rs.getObject("reservation_id", UUID.class),
                rs.getObject("owner_id", UUID.class), MessageType.valueOf(rs.getString("message_type")),
                rs.getString("recipient_email"), rs.getInt("revision"), MessageStatus.valueOf(rs.getString("status")),
                rs.getTimestamp("scheduled_at").toInstant(), rs.getTimestamp("next_attempt_at").toInstant(),
                rs.getInt("attempts"), instant(rs.getTimestamp("processing_started_at")),
                instant(rs.getTimestamp("sent_at")), rs.getString("last_error"), rs.getBoolean("codes_prepared"),
                rs.getString("encryption_key_id"), rs.getBytes("nonce"), rs.getBytes("encrypted_payload"),
                instant(rs.getTimestamp("payload_expires_at")), rs.getTimestamp("created_at").toInstant());
    }

    private static GuestMessageView mapView(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new GuestMessageView(rs.getObject("id", UUID.class), rs.getObject("reservation_id", UUID.class),
                MessageType.valueOf(rs.getString("message_type")), rs.getString("recipient_email"),
                MessageStatus.valueOf(rs.getString("status")), rs.getTimestamp("scheduled_at").toInstant(),
                instant(rs.getTimestamp("sent_at")), rs.getInt("attempts"), rs.getString("last_error"),
                rs.getTimestamp("created_at").toInstant());
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    public record FailedMessage(UUID id, UUID ownerId, UUID reservationId, MessageType type, String errorCategory) {
    }

    public record GuestLinkRecord(UUID reservationId, String tokenHash, String encryptionKeyId,
                                  byte[] nonce, byte[] ciphertext, Instant expiresAt, Instant revokedAt) {
        public GuestLinkRecord(String tokenHash, String encryptionKeyId, byte[] nonce, byte[] ciphertext,
                               Instant expiresAt, Instant revokedAt) {
            this(null, tokenHash, encryptionKeyId, nonce, ciphertext, expiresAt, revokedAt);
        }
    }

}
