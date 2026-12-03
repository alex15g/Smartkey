package com.smartkey.owner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import com.smartkey.device.DeviceTestSupport;
import com.smartkey.messaging.domain.EmailContent;
import com.smartkey.messaging.service.GuestMessageDispatcher;
import com.smartkey.messaging.service.GuestReservationLinkService;
import com.smartkey.messaging.smtp.EmailSender;
import com.smartkey.messaging.smtp.MailDeliveryException;

class OwnerCoreEventNotificationIntegrationTest extends DeviceTestSupport {

    private static final String MESSAGE_KEY = newMessageKey();

    @Autowired
    private GuestMessageDispatcher dispatcher;

    @Autowired
    private OwnerAccessWatchdog watchdog;

    @Autowired
    private OwnerNotificationRepository notificationRepository;

    @Autowired
    private GuestReservationLinkService links;

    @Autowired
    private TransactionTemplate transactions;

    @MockitoBean
    private EmailSender emailSender;

    @DynamicPropertySource
    static void messagingProperties(DynamicPropertyRegistry registry) {
        registry.add("smartkey.messaging.encryption-key", () -> MESSAGE_KEY);
        registry.add("smartkey.messaging.encryption-key-id", () -> "test-runtime-key");
        registry.add("smartkey.messaging.timezone", () -> "UTC");
        registry.add("smartkey.messaging.max-attempts", () -> "5");
        registry.add("smartkey.messaging.retry-base", () -> "PT1S");
    }

    @BeforeEach
    void resetSender() {
        jdbc.update("update guest_messages set status = 'CANCELLED', encryption_key_id = null, nonce = null, "
                + "encrypted_payload = null, payload_expires_at = null "
                + "where status in ('SCHEDULED', 'PENDING', 'RETRYING', 'PROCESSING')");
        reset(emailSender);
        when(emailSender.isConfigured()).thenReturn(true);
    }

    //guest cancellation

    @Test
    void guestCancellationNotifiesTheOwnerOnceAndOwnerCancellationDoesNot() throws Exception {
        String ownerToken = registerAndGetToken();
        String otherOwnerToken = registerAndGetToken();
        String slug = publishProperty(ownerToken);
        String cabinId = createCabin(ownerToken);
        Instant checkIn = Instant.now().plus(5, ChronoUnit.DAYS);
        UUID guestCancelled = publicBooking(slug, cabinId, checkIn);
        String token = guestToken(guestCancelled);

        mvc.perform(post("/api/public/reservations/" + token + "/cancel")).andExpect(status().isNoContent());
        mvc.perform(post("/api/public/reservations/" + token + "/cancel")).andExpect(status().isNotFound());

        assertThat(count("GUEST_CANCELLATION", guestCancelled)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select email_status from owner_notifications where category = "
                + "'GUEST_CANCELLATION' and source_id = ?", String.class, guestCancelled)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("select body from owner_notifications where category = "
                + "'GUEST_CANCELLATION' and source_id = ?", String.class, guestCancelled)).contains("test guest");
        mvc.perform(get("/api/owner/notifications").header("Authorization", "Bearer " + otherOwnerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.category == 'GUEST_CANCELLATION')]").isEmpty());

        UUID ownerCancelled = publicBooking(slug, cabinId, checkIn.plus(10, ChronoUnit.DAYS));
        mvc.perform(post("/api/reservations/" + ownerCancelled + "/cancel")
                        .header("Authorization", "Bearer " + ownerToken)).andExpect(status().isOk());
        assertThat(count("GUEST_CANCELLATION", ownerCancelled)).isZero();
    }

    //failed guest messages

    @Test
    void permanentFailureNotifiesOnceAndRetryableFailureDoesNot() throws Exception {
        Setup setup = setupStay(Instant.now().plus(5, ChronoUnit.DAYS), Instant.now().plus(7, ChronoUnit.DAYS));
        UUID reservationId = UUID.fromString(setup.reservationId());
        doThrow(new MailDeliveryException("SMTP_TEMPORARY_FAILURE", true)).when(emailSender)
                .send(any(UUID.class), anyString(), any(EmailContent.class));
        dispatcher.dispatchDue();
        assertThat(failedNotifications(reservationId)).isZero();

        reset(emailSender);
        when(emailSender.isConfigured()).thenReturn(true);
        doThrow(new MailDeliveryException("SMTP_PERMANENT_REJECTION", false)).when(emailSender)
                .send(any(UUID.class), anyString(), any(EmailContent.class));
        jdbc.update("update guest_messages set next_attempt_at = now() - interval '1 second' "
                + "where reservation_id = ? and status = 'RETRYING'", reservationId);
        dispatcher.dispatchDue();
        dispatcher.dispatchDue();

        UUID messageId = jdbc.queryForObject("select id from guest_messages where reservation_id = ? and status = "
                + "'FAILED'", UUID.class, reservationId);
        assertThat(failedNotifications(reservationId)).isEqualTo(1);
        assertThat(count("GUEST_MESSAGE_FAILED", messageId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select email_status from owner_notifications where source_id = ?",
                String.class, messageId)).isEqualTo("PENDING");
    }

    @Test
    void exhaustedRetriesNotifyOncePerMessageAcrossRepeatedRuns() throws Exception {
        Setup setup = setupStay(Instant.now().plus(5, ChronoUnit.DAYS), Instant.now().plus(7, ChronoUnit.DAYS));
        UUID reservationId = UUID.fromString(setup.reservationId());
        jdbc.update("update guest_messages set status = 'RETRYING', attempts = 5, "
                + "next_attempt_at = now() - interval '1 second' where reservation_id = ? "
                + "and message_type = 'D2_CONFIRMATION'", reservationId);

        dispatcher.dispatchDue();
        dispatcher.dispatchDue();

        assertThat(failedNotifications(reservationId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select body from owner_notifications where category = "
                + "'GUEST_MESSAGE_FAILED' and entity_id = ?", String.class, reservationId))
                .contains("RETRY_LIMIT_REACHED");
    }

    @Test
    void failedAccessCodesMessageTellsTheOwnerTheGuestHasNoCodes() throws Exception {
        Setup setup = setupStay(Instant.now().plus(5, ChronoUnit.DAYS), Instant.now().plus(7, ChronoUnit.DAYS));
        UUID reservationId = UUID.fromString(setup.reservationId());
        jdbc.update("update guest_messages set status = 'RETRYING', attempts = 5, "
                + "next_attempt_at = now() - interval '1 second' where reservation_id = ? "
                + "and message_type = 'D4_ACCESS_CODES'", reservationId);

        dispatcher.dispatchDue();

        String title = jdbc.queryForObject("select title from owner_notifications where category = "
                + "'GUEST_MESSAGE_FAILED' and entity_id = ?", String.class, reservationId);
        assertThat(title).isEqualTo("Codurile de acces nu au putut fi trimise");
    }

    @Test
    void departureReminderFailureCausedByUndeliveredCodesDoesNotNotify() throws Exception {
        Setup setup = setupStay(Instant.now().plus(5, ChronoUnit.DAYS), Instant.now().plus(7, ChronoUnit.DAYS));
        UUID reservationId = UUID.fromString(setup.reservationId());
        jdbc.update("update guest_messages set status = 'FAILED', last_error = 'SMTP_PERMANENT_REJECTION', "
                + "encrypted_payload = null, nonce = null, encryption_key_id = null, payload_expires_at = null "
                + "where reservation_id = ? and message_type = 'D4_ACCESS_CODES'", reservationId);
        jdbc.update("update guest_messages set status = 'PENDING', scheduled_at = now() - interval '1 second', "
                + "next_attempt_at = now() - interval '1 second' where reservation_id = ? "
                + "and message_type = 'D5_DEPARTURE_REMINDER'", reservationId);

        dispatcher.dispatchDue();

        assertThat(jdbc.queryForObject("select last_error from guest_messages where reservation_id = ? and "
                + "message_type = 'D5_DEPARTURE_REMINDER'", String.class, reservationId)).isEqualTo("D4_NOT_DELIVERED");
        assertThat(failedNotifications(reservationId)).isZero();
    }

    //missing codes before arrival, fixed clock

    @Test
    void missingCodesAlertWaitsForTheLeadAndTheGraceAndIsSentOnce() throws Exception {
        Instant checkIn = checkInAt15Utc(10);
        Setup setup = setupStay(checkIn, checkIn.plus(2, ChronoUnit.DAYS));
        UUID reservationId = UUID.fromString(setup.reservationId());
        String otherOwnerToken = registerAndGetToken();

        //the code message is due at 09:00 on the arrival day in the property zone (r12), read from the stored row
        Instant codesDue = jdbc.queryForObject("select scheduled_at from guest_messages where reservation_id = ? "
                + "and message_type = 'D4_ACCESS_CODES'", java.sql.Timestamp.class, reservationId).toInstant();
        watchdog.notifyMissingAccessCodes(codesDue.minus(Duration.ofHours(1)));
        assertThat(count("ACCESS_CODES_MISSING", reservationId)).isZero();
        watchdog.notifyMissingAccessCodes(codesDue.plus(Duration.ofMinutes(10)));
        assertThat(count("ACCESS_CODES_MISSING", reservationId)).isZero();

        Instant alertAt = codesDue.plus(Duration.ofMinutes(40));
        watchdog.notifyMissingAccessCodes(alertAt);
        watchdog.notifyMissingAccessCodes(alertAt.plus(Duration.ofMinutes(5)));
        watchdog.notifyMissingAccessCodes(checkIn.plus(Duration.ofHours(1)));

        assertThat(count("ACCESS_CODES_MISSING", reservationId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select email_status from owner_notifications where category = "
                + "'ACCESS_CODES_MISSING' and source_id = ?", String.class, reservationId)).isEqualTo("PENDING");
        mvc.perform(get("/api/owner/notifications").header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.category == 'ACCESS_CODES_MISSING')]").isNotEmpty());
        mvc.perform(get("/api/owner/notifications").header("Authorization", "Bearer " + otherOwnerToken))
                .andExpect(jsonPath("$.items[?(@.category == 'ACCESS_CODES_MISSING')]").isEmpty());
    }

    @Test
    void missingCodesAlertIsSkippedWhenCodesWereDeliveredOrTheStayIsNotActive() throws Exception {
        Instant checkIn = checkInAt15Utc(12);
        Instant late = checkIn.minus(Duration.ofHours(3));

        Setup delivered = setupStay(checkIn, checkIn.plus(2, ChronoUnit.DAYS));
        jdbc.update("update guest_messages set status = 'SENT' where reservation_id = ? "
                + "and message_type = 'D4_ACCESS_CODES'", UUID.fromString(delivered.reservationId()));

        Setup cancelled = setupStay(checkIn, checkIn.plus(2, ChronoUnit.DAYS));
        mvc.perform(post("/api/reservations/" + cancelled.reservationId() + "/cancel")
                .header("Authorization", "Bearer " + cancelled.token())).andExpect(status().isOk());

        Setup ended = setupStay(checkIn, checkIn.plus(2, ChronoUnit.DAYS));

        //a stay that is already over is never alerted
        watchdog.notifyMissingAccessCodes(checkIn.plus(Duration.ofDays(3)));
        assertThat(count("ACCESS_CODES_MISSING", UUID.fromString(ended.reservationId()))).isZero();

        watchdog.notifyMissingAccessCodes(late);
        assertThat(count("ACCESS_CODES_MISSING", UUID.fromString(delivered.reservationId()))).isZero();
        assertThat(count("ACCESS_CODES_MISSING", UUID.fromString(cancelled.reservationId()))).isZero();
    }

    @Test
    void shorterLeadFromTheConfigurationDelaysTheAlert() throws Exception {
        Instant checkIn = checkInAt15Utc(14);
        Setup setup = setupStay(checkIn, checkIn.plus(2, ChronoUnit.DAYS));
        UUID reservationId = UUID.fromString(setup.reservationId());
        OwnerAccessWatchdog shortLead = new OwnerAccessWatchdog(notificationRepository,
                new OwnerNotificationProperties(Duration.ofHours(1), Duration.ofMinutes(30)));

        shortLead.notifyMissingAccessCodes(checkIn.minus(Duration.ofHours(3)));
        assertThat(count("ACCESS_CODES_MISSING", reservationId)).isZero();
        shortLead.notifyMissingAccessCodes(checkIn.minus(Duration.ofMinutes(30)));
        assertThat(count("ACCESS_CODES_MISSING", reservationId)).isEqualTo(1);
    }

    private UUID publicBooking(String slug, String cabinId, Instant checkIn) throws Exception {
        MvcResult created = mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(publicReservationBody(slug, cabinId, "guest-" + UUID.randomUUID() + "@example.test",
                                checkIn, checkIn.plus(2, ChronoUnit.DAYS))))
                .andExpect(status().isCreated()).andReturn();
        return UUID.fromString(readField(created, "id"));
    }

    //the guest link already exists after the public booking, the token is the last path segment
    private String guestToken(UUID reservationId) {
        String url = transactions.execute(status -> links.urlFor(reservationId));
        return url.substring(url.lastIndexOf('/') + 1);
    }

    private Instant checkInAt15Utc(int daysAhead) {
        return LocalDate.now(ZoneOffset.UTC).plusDays(daysAhead).atTime(15, 0).toInstant(ZoneOffset.UTC);
    }

    private int count(String category, UUID sourceId) {
        return jdbc.queryForObject("select count(*) from owner_notifications where category = ? and source_id = ?",
                Integer.class, category, sourceId);
    }

    private int failedNotifications(UUID reservationId) {
        return jdbc.queryForObject("select count(*) from owner_notifications where category = "
                + "'GUEST_MESSAGE_FAILED' and entity_id = ?", Integer.class, reservationId);
    }

    private static String newMessageKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }
}
