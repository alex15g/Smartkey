package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.smartkey.access.service.CodeHasher;
import com.smartkey.messaging.domain.EmailContent;
import com.smartkey.messaging.domain.MessageType;
import com.smartkey.messaging.service.GuestMessageDispatcher;
import com.smartkey.messaging.smtp.EmailSender;
import com.smartkey.messaging.smtp.MailDeliveryException;
import com.smartkey.reservation.service.ReservationGateway;
import com.smartkey.reservation.service.ReservationService;

class GuestMessagingIntegrationTest extends DeviceTestSupport {

    private static final String MESSAGE_KEY = newMessageKey();
    private static final Pattern ARRIVAL_PIN = Pattern.compile("Arrival PIN is (\\d{6})");
    private static final Pattern DEPARTURE_PIN = Pattern.compile("Departure PIN is (\\d{6})");

    @Autowired
    private GuestMessageDispatcher dispatcher;

    @Autowired
    private ReservationGateway reservations;

    @Autowired
    private ReservationService reservationService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private CodeHasher codeHasher;

    @MockitoBean
    private EmailSender emailSender;

    private final List<EmailContent> accepted = new ArrayList<>();

    @DynamicPropertySource
    static void messagingProperties(DynamicPropertyRegistry registry) {
        registry.add("smartkey.messaging.encryption-key", () -> MESSAGE_KEY);
        registry.add("smartkey.messaging.encryption-key-id", () -> "test-runtime-key");
        registry.add("smartkey.messaging.timezone", () -> "UTC");
        registry.add("smartkey.messaging.max-attempts", () -> "5");
        registry.add("smartkey.messaging.retry-base", () -> "PT1S");
    }

    @BeforeEach
    void configureMockSender() {
        jdbc.update("update guest_messages set status = 'CANCELLED', encryption_key_id = null, nonce = null, "
                + "encrypted_payload = null, payload_expires_at = null "
                + "where status in ('SCHEDULED', 'PENDING', 'RETRYING', 'PROCESSING')");
        accepted.clear();
        reset(emailSender);
        when(emailSender.isConfigured()).thenReturn(true);
        doAnswer(invocation -> {
            UUID messageId = invocation.getArgument(0);
            String body = invocation.<EmailContent>getArgument(2).htmlBody();
            byte[] payload = jdbc.queryForObject("select encrypted_payload from guest_messages where id = ?",
                    byte[].class, messageId);
            String encodedCiphertext = Base64.getEncoder().encodeToString(payload);
            Matcher arrival = ARRIVAL_PIN.matcher(body);
            Matcher departure = DEPARTURE_PIN.matcher(body);
            if (arrival.find()) assertThat(encodedCiphertext).doesNotContain(arrival.group(1));
            if (departure.find()) assertThat(encodedCiphertext).doesNotContain(departure.group(1));
            accepted.add(invocation.getArgument(2));
            return null;
        }).when(emailSender).send(any(UUID.class), anyString(), any(EmailContent.class));
    }

    @Test
    void d4DeliversBothActiveCodesAndD5DoesNotGenerateOrRepeatOne() throws Exception {
        Setup setup = setupAroundNow();
        UUID reservationId = UUID.fromString(setup.reservationId());
        jdbc.update("update guest_messages set status = 'CANCELLED', encrypted_payload = null, nonce = null, "
                        + "encryption_key_id = null, payload_expires_at = null where reservation_id = ? "
                        + "and message_type in ('D2_CONFIRMATION', 'D3_ARRIVAL_INSTRUCTIONS') "
                        + "and status in ('SCHEDULED', 'PENDING', 'RETRYING')", reservationId);
        jdbc.update("update guest_messages set scheduled_at = now() + interval '1 hour', "
                        + "next_attempt_at = now() + interval '1 hour' where reservation_id = ? "
                        + "and message_type = 'D5_DEPARTURE_REMINDER'", reservationId);
        setDue(reservationId, MessageType.D4_ACCESS_CODES);

        assertThat(dispatcher.dispatchDue()).isEqualTo(1);
        EmailContent d4 = accepted.getFirst();
        String arrival = capture(ARRIVAL_PIN, d4.htmlBody());
        String departure = capture(DEPARTURE_PIN, d4.htmlBody());
        assertThat(arrival).isNotEqualTo(departure);

        String arrivalHmac = jdbc.queryForObject("select arrival_code_hmac from access_codes "
                + "where reservation_id = ? and revoked_at is null", String.class, reservationId);
        String departureHmac = jdbc.queryForObject("select departure_code_hmac from access_codes "
                + "where reservation_id = ? and revoked_at is null", String.class, reservationId);
        assertThat(arrivalHmac).isEqualTo(codeHasher.hash(UUID.fromString(setup.cabinId()), setup.deviceId(), arrival));
        assertThat(departureHmac).isEqualTo(codeHasher.hash(UUID.fromString(setup.cabinId()), setup.deviceId(), departure));
        assertThat(jdbc.queryForObject("select encrypted_payload from guest_messages where reservation_id = ? "
                + "and message_type = 'D4_ACCESS_CODES' and status = 'SENT'", byte[].class, reservationId)).isNull();

        accepted.clear();
        setDue(reservationId, MessageType.D5_DEPARTURE_REMINDER);
        int codeCountBeforeReminder = jdbc.queryForObject("select count(*) from access_codes "
                + "where reservation_id = ? and revoked_at is null", Integer.class, reservationId);
        assertThat(dispatcher.dispatchDue()).isEqualTo(1);
        assertThat(accepted).hasSize(1);
        assertThat(accepted.getFirst().htmlBody()).contains("Departure PIN you received earlier")
                .doesNotContain(departure);
        assertThat(jdbc.queryForObject("select count(*) from access_codes "
                + "where reservation_id = ? and revoked_at is null", Integer.class, reservationId))
                .isEqualTo(codeCountBeforeReminder);
    }

    @Test
    void publicConfirmationCreatesD2MessageForTheReservationOwner() throws Exception {
        String ownerToken = registerAndGetToken();
        String propertySlug = publishProperty(ownerToken);
        String cabinId = createCabin(ownerToken);
        Instant beforeConfirmation = Instant.now();
        String request = publicReservationBody(propertySlug, cabinId, "guest-" + UUID.randomUUID() + "@example.com",
                beforeConfirmation.plus(2, ChronoUnit.DAYS), beforeConfirmation.plus(4, ChronoUnit.DAYS));
        MvcResult created = mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING")).andReturn();
        UUID reservationId = UUID.fromString(readField(created, "id"));
        UUID ownerId = jdbc.queryForObject("select p.owner_id from cabins c "
                + "join properties p on p.id = c.property_id where c.id = ?", UUID.class, UUID.fromString(cabinId));

        Instant confirmationStartedAt = Instant.now();
        mvc.perform(post("/api/reservations/" + reservationId + "/confirm")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
        Instant confirmationFinishedAt = Instant.now();

        assertThat(jdbc.queryForObject("select status from reservations where id = ?", String.class, reservationId))
                .isEqualTo("CONFIRMED");
        assertThat(jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                + "and owner_id = ? and message_type = 'D2_CONFIRMATION'", Integer.class, reservationId, ownerId))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("select status from guest_messages where reservation_id = ? "
                + "and message_type = 'D2_CONFIRMATION'", String.class, reservationId)).isEqualTo("PENDING");
        Instant scheduledAt = jdbc.queryForObject("select scheduled_at from guest_messages "
                + "where reservation_id = ? and message_type = 'D2_CONFIRMATION'", (rs, row) ->
                rs.getTimestamp(1).toInstant(), reservationId);
        assertThat(scheduledAt).isBetween(confirmationStartedAt.minusSeconds(1), confirmationFinishedAt.plusSeconds(1));
        assertThat(beforeConfirmation).isBefore(scheduledAt);
    }

    @Test
    void publicBookingReturnsGuestLinkOnceAndSchedulesOneRequestReceivedEmail() throws Exception {
        String ownerToken = registerAndGetToken();
        String slug = publishProperty(ownerToken);
        String cabinId = createCabin(ownerToken);
        Instant base = Instant.now();
        String body = publicReservationBody(slug, cabinId, "guest-" + UUID.randomUUID() + "@example.com",
                base.plus(40, ChronoUnit.DAYS), base.plus(42, ChronoUnit.DAYS));
        String key = "fn04-" + UUID.randomUUID();

        MvcResult first = mvc.perform(post("/api/public/properties/" + slug + "/reservations")
                        .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING")).andReturn();
        assertThat(first.getResponse().getHeader("Cache-Control")).contains("no-store");
        String url = readField(first, "guestReservationUrl");
        UUID reservationId = UUID.fromString(readField(first, "id"));
        Matcher link = Pattern.compile("^http://localhost:3000/reservations/([A-Za-z0-9_-]{43})$").matcher(url);
        assertThat(link.matches()).isTrue();
        String tokenHash = jdbc.queryForObject("select token_hash from reservation_guest_links "
                + "where reservation_id = ?", String.class, reservationId);

        //replaying the same key returns the same link and creates nothing new
        MvcResult replay = mvc.perform(post("/api/public/properties/" + slug + "/reservations")
                        .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn();
        assertThat(readField(replay, "guestReservationUrl")).isEqualTo(url);
        assertThat(readField(replay, "id")).isEqualTo(reservationId.toString());
        assertThat(jdbc.queryForObject("select count(*) from reservation_guest_links where reservation_id = ?",
                Integer.class, reservationId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select token_hash from reservation_guest_links where reservation_id = ?",
                String.class, reservationId)).isEqualTo(tokenHash);
        assertThat(jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ?",
                Integer.class, reservationId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                + "and message_type = 'D2A_REQUEST_RECEIVED'", Integer.class, reservationId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select expires_at > check_out_at from reservation_guest_links l "
                + "join reservations r on r.id = l.reservation_id where r.id = ?", Boolean.class, reservationId))
                .isTrue();

        //the email carries the same link and no pin
        assertThat(dispatcher.dispatchDue()).isEqualTo(1);
        assertThat(accepted).hasSize(1);
        assertThat(accepted.getFirst().htmlBody()).contains("href=\"" + url + "\"");
        assertThat(Pattern.compile("(?<!\\d)\\d{6}(?!\\d)").matcher(accepted.getFirst().htmlBody()).find())
                .isFalse();

        //the guest page shows the pending request and never a pin
        MvcResult page = mvc.perform(get("/api/public/reservations/" + link.group(1)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING")).andReturn();
        assertThat(page.getResponse().getContentAsString()).doesNotContain("arrivalCode", "departureCode");
        assertThat(Pattern.compile("(?<!\\d)\\d{6}(?!\\d)").matcher(page.getResponse().getContentAsString())
                .find()).isFalse();
    }

    @Test
    void confirmationReusesTheGuestLinkAndCancelsAnUnsentRequestReceivedEmail() throws Exception {
        String ownerToken = registerAndGetToken();
        String slug = publishProperty(ownerToken);
        String cabinId = createCabin(ownerToken);
        Instant base = Instant.now();
        MvcResult created = mvc.perform(post("/api/public/properties/" + slug + "/reservations")
                        .header("Idempotency-Key", "fn04-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(publicReservationBody(slug, cabinId, "guest-" + UUID.randomUUID() + "@example.com",
                                base.plus(40, ChronoUnit.DAYS), base.plus(42, ChronoUnit.DAYS))))
                .andExpect(status().isCreated()).andReturn();
        UUID reservationId = UUID.fromString(readField(created, "id"));
        String tokenHash = jdbc.queryForObject("select token_hash from reservation_guest_links "
                + "where reservation_id = ?", String.class, reservationId);

        mvc.perform(post("/api/reservations/" + reservationId + "/confirm")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk());

        assertThat(statusOf(reservationId, MessageType.D2A_REQUEST_RECEIVED)).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                + "and message_type = 'D2_CONFIRMATION'", Integer.class, reservationId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select token_hash from reservation_guest_links where reservation_id = ?",
                String.class, reservationId)).isEqualTo(tokenHash);
    }

    @Test
    void rolledBackConfirmationDoesNotLeaveReservationOrGuestMessageChanges() throws Exception {
        String ownerToken = registerAndGetToken();
        String propertySlug = publishProperty(ownerToken);
        String cabinId = createCabin(ownerToken);
        Instant checkIn = Instant.now().plus(2, ChronoUnit.DAYS);
        String request = publicReservationBody(propertySlug, cabinId, "guest-" + UUID.randomUUID() + "@example.com",
                checkIn, checkIn.plus(2, ChronoUnit.DAYS));
        MvcResult created = mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING")).andReturn();
        UUID reservationId = UUID.fromString(readField(created, "id"));
        UUID ownerId = jdbc.queryForObject("select p.owner_id from cabins c "
                + "join properties p on p.id = c.property_id where c.id = ?", UUID.class, UUID.fromString(cabinId));

        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            reservationService.confirmForOwner(reservationId, ownerId);
            throw new IllegalStateException("force transaction rollback");
        })).isInstanceOf(IllegalStateException.class).hasMessage("force transaction rollback");

        assertThat(jdbc.queryForObject("select status from reservations where id = ?", String.class, reservationId))
                .isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                + "and message_type = 'D2_CONFIRMATION'", Integer.class, reservationId)).isZero();
    }

    @Test
    void d5WaitsForDeliveredD4AndDoesNotCountWaitingAsAnAttempt() throws Exception {
        Setup setup = setupAroundNow();
        UUID reservationId = UUID.fromString(setup.reservationId());
        cancelOtherMessages(reservationId, MessageType.D5_DEPARTURE_REMINDER);
        jdbc.update("update guest_messages set status = 'SCHEDULED', scheduled_at = now() + interval '1 hour', "
                        + "next_attempt_at = now() + interval '1 hour', last_error = null "
                        + "where reservation_id = ? and message_type = 'D4_ACCESS_CODES'", reservationId);
        setDue(reservationId, MessageType.D5_DEPARTURE_REMINDER);

        assertThat(dispatcher.dispatchDue()).isZero();
        assertThat(statusOf(reservationId, MessageType.D5_DEPARTURE_REMINDER)).isEqualTo("RETRYING");
        assertThat(attemptsOf(reservationId, MessageType.D5_DEPARTURE_REMINDER)).isZero();
        assertThat(accepted).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from access_codes where reservation_id = ?",
                Integer.class, reservationId)).isZero();

        jdbc.update("update guest_messages set status = 'SENT' where reservation_id = ? "
                + "and message_type = 'D4_ACCESS_CODES'", reservationId);
        setDue(reservationId, MessageType.D5_DEPARTURE_REMINDER);
        assertThat(dispatcher.dispatchDue()).isEqualTo(1);
        assertThat(statusOf(reservationId, MessageType.D5_DEPARTURE_REMINDER)).isEqualTo("SENT");
        assertThat(attemptsOf(reservationId, MessageType.D5_DEPARTURE_REMINDER)).isEqualTo(1);
    }

    @Test
    void d5FailsWhenD4FailsAndCanBeRearmedAfterCodesAreReissued() throws Exception {
        Setup setup = setupAroundNow();
        UUID reservationId = UUID.fromString(setup.reservationId());
        cancelOtherMessages(reservationId, MessageType.D5_DEPARTURE_REMINDER);
        jdbc.update("update guest_messages set status = 'FAILED', last_error = 'SMTP_PERMANENT_REJECTION', "
                        + "encrypted_payload = null, nonce = null, encryption_key_id = null, payload_expires_at = null "
                        + "where reservation_id = ? and message_type = 'D4_ACCESS_CODES'", reservationId);
        setDue(reservationId, MessageType.D5_DEPARTURE_REMINDER);

        assertThat(dispatcher.dispatchDue()).isZero();
        assertThat(statusOf(reservationId, MessageType.D5_DEPARTURE_REMINDER)).isEqualTo("FAILED");
        assertThat(attemptsOf(reservationId, MessageType.D5_DEPARTURE_REMINDER)).isZero();
        assertThat(jdbc.queryForObject("select last_error from guest_messages where reservation_id = ? "
                + "and message_type = 'D5_DEPARTURE_REMINDER'", String.class, reservationId))
                .isEqualTo("D4_NOT_DELIVERED");
        assertThat(jdbc.queryForObject("select encrypted_payload from guest_messages where reservation_id = ? "
                + "and message_type = 'D5_DEPARTURE_REMINDER'", byte[].class, reservationId)).isNull();

        assertThat(issueCode(setup)).matches("\\d{6}");
        assertThat(jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                + "and message_type = 'D5_DEPARTURE_REMINDER'", Integer.class, reservationId)).isEqualTo(2);
        setDue(reservationId, MessageType.D4_ACCESS_CODES);
        setDue(reservationId, MessageType.D5_DEPARTURE_REMINDER);
        assertThat(dispatcher.dispatchDue()).isEqualTo(2);
        assertThat(statusOf(reservationId, MessageType.D4_ACCESS_CODES)).isEqualTo("SENT");
        assertThat(statusOf(reservationId, MessageType.D5_DEPARTURE_REMINDER)).isEqualTo("SENT");
    }

    @Test
    void futureReservationKeepsArrivalInstructionsScheduled() throws Exception {
        Setup setup = setupStay(Instant.now().plusSeconds(5 * 24 * 60 * 60),
                Instant.now().plusSeconds(7 * 24 * 60 * 60));
        UUID reservationId = UUID.fromString(setup.reservationId());

        assertThat(statusOf(reservationId, MessageType.D3_ARRIVAL_INSTRUCTIONS)).isEqualTo("SCHEDULED");
        assertThat(dispatcher.dispatchDue()).isEqualTo(1);
        assertThat(accepted).hasSize(1);
        assertThat(statusOf(reservationId, MessageType.D3_ARRIVAL_INSTRUCTIONS)).isEqualTo("SCHEDULED");
    }

    @Test
    void checkedOutSchedulesOnePostStayReviewMessageWithoutIssuingCodes() throws Exception {
        Setup setup = setupAroundNow();
        UUID reservationId = UUID.fromString(setup.reservationId());
        assertThat(reservations.markCheckedInReservation(reservationId)).isTrue();
        int codesBefore = jdbc.queryForObject("select count(*) from access_codes where reservation_id = ?",
                Integer.class, reservationId);

        assertThat(reservations.markCheckedOutReservation(reservationId, Instant.now())).isTrue();
        assertThat(reservations.markCheckedOutReservation(reservationId, Instant.now())).isFalse();

        assertThat(jdbc.queryForObject("select status from reservations where id = ?", String.class, reservationId))
                .isEqualTo("CHECKED_OUT");
        assertThat(jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                + "and message_type = 'D6_POST_STAY_REVIEW'", Integer.class, reservationId)).isEqualTo(1);
        assertThat(statusOf(reservationId, MessageType.D6_POST_STAY_REVIEW)).isEqualTo("SCHEDULED");
        assertThat(jdbc.queryForObject("select count(*) from access_codes where reservation_id = ?",
                Integer.class, reservationId)).isEqualTo(codesBefore);

        setDue(reservationId, MessageType.D6_POST_STAY_REVIEW);
        assertThat(dispatcher.dispatchDue()).isEqualTo(1);
        assertThat(accepted.getFirst().htmlBody().toLowerCase()).contains("thank", "review");
        assertThat(statusOf(reservationId, MessageType.D6_POST_STAY_REVIEW)).isEqualTo("SENT");
    }

    @Test
    void checkedOutMessageIsRolledBackWithTheReservationTransaction() throws Exception {
        Setup setup = setupAroundNow();
        UUID reservationId = UUID.fromString(setup.reservationId());
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            assertThat(reservations.markCheckedInReservation(reservationId)).isTrue();
            assertThat(reservations.markCheckedOutReservation(reservationId, Instant.now())).isTrue();
            assertThat(jdbc.queryForObject("select status from reservations where id = ?", String.class, reservationId))
                    .isEqualTo("CHECKED_OUT");
            assertThat(jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                    + "and message_type = 'D6_POST_STAY_REVIEW'", Integer.class, reservationId)).isEqualTo(1);
            throw new IllegalStateException("force checkout transaction rollback");
        })).isInstanceOf(IllegalStateException.class).hasMessage("force checkout transaction rollback");

        assertThat(jdbc.queryForObject("select status from reservations where id = ?", String.class, reservationId))
                .isEqualTo("CONFIRMED");
        assertThat(jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                + "and message_type = 'D6_POST_STAY_REVIEW'", Integer.class, reservationId)).isZero();
    }

    @Test
    void confirmationEmailLinkOpensReadOnlyGuestReservationWithoutCaching() throws Exception {
        Setup setup = setupAroundNow();
        UUID reservationId = UUID.fromString(setup.reservationId());
        cancelOtherMessages(reservationId, MessageType.D2_CONFIRMATION);
        setDue(reservationId, MessageType.D2_CONFIRMATION);

        assertThat(dispatcher.dispatchDue()).isEqualTo(1);
        Matcher linkMatcher = Pattern.compile("href=\\\"http://localhost:3000/reservations/([A-Za-z0-9_-]+)\\\"")
                .matcher(accepted.getFirst().htmlBody());
        assertThat(linkMatcher.find()).isTrue();
        String token = linkMatcher.group(1);

        MvcResult guestPage = mvc.perform(get("/api/public/reservations/" + token))
                .andExpect(status().isOk()).andReturn();
        assertThat(guestPage.getResponse().getHeader("Cache-Control")).contains("no-store");
        assertThat(guestPage.getResponse().getHeader("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(guestPage.getResponse().getContentAsString()).contains("ion popescu", "cabana lac")
                .doesNotContain("arrivalCode", "departureCode", "guestEmail", "ownerId", "reservationId");
        assertThat(Pattern.compile("(?<!\\d)\\d{6}(?!\\d)")
                .matcher(guestPage.getResponse().getContentAsString()).find()).isFalse();
    }

    @Test
    void guestLinkAllowsCancellationOnlyThroughTheAcceptedReservationLifecycle() throws Exception {
        String ownerToken = registerAndGetToken();
        String slug = publishProperty(ownerToken);
        String cabinId = createCabin(ownerToken);
        Instant checkIn = Instant.now().plus(3, ChronoUnit.DAYS);
        Instant checkOut = checkIn.plus(2, ChronoUnit.DAYS);
        String email = "cancel-" + UUID.randomUUID() + "@example.test";
        MvcResult created = mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(publicReservationBody(slug, cabinId, email, checkIn, checkOut)))
                .andExpect(status().isCreated()).andReturn();
        UUID reservationId = UUID.fromString(readField(created, "id"));
        mvc.perform(post("/api/reservations/" + reservationId + "/confirm")
                        .header("Authorization", "Bearer " + ownerToken)).andExpect(status().isOk());
        setDue(reservationId, MessageType.D2_CONFIRMATION);
        assertThat(dispatcher.dispatchDue()).isEqualTo(1);
        Matcher matcher = Pattern.compile("href=\\\"http://localhost:3000/reservations/([A-Za-z0-9_-]+)\\\"")
                .matcher(accepted.getFirst().htmlBody());
        assertThat(matcher.find()).isTrue();
        String token = matcher.group(1);

        mvc.perform(get("/api/public/reservations/" + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cancellationAllowed").value(true))
                .andExpect(jsonPath("$.paymentStatus").value("NOT_RECORDED"))
                .andExpect(jsonPath("$.arrivalCode").doesNotExist());
        mvc.perform(post("/api/public/reservations/" + token + "/cancel"))
                .andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("select status from reservations where id = ?", String.class, reservationId))
                .isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("select count(*) from access_codes where reservation_id = ? "
                + "and revoked_at is null", Integer.class, reservationId)).isZero();
        assertThat(jdbc.queryForObject("select revoked_at from reservation_guest_links where reservation_id = ?",
                java.sql.Timestamp.class, reservationId)).isNotNull();
        //only the cancellation email (D7) is left to send
        assertThat(jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                + "and message_type <> 'D7_CANCELLATION' "
                + "and status in ('SCHEDULED', 'PENDING', 'RETRYING', 'PROCESSING')", Integer.class, reservationId)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                + "and message_type = 'D7_CANCELLATION'", Integer.class, reservationId)).isEqualTo(1);
        mvc.perform(get("/api/public/reservations/" + token)).andExpect(status().isNotFound());
    }

    @Test
    void expiredGuestLinkIsRejectedAndEncryptedTokenIsCleared() throws Exception {
        Setup setup = setupAroundNow();
        UUID reservationId = UUID.fromString(setup.reservationId());
        cancelOtherMessages(reservationId, MessageType.D2_CONFIRMATION);
        setDue(reservationId, MessageType.D2_CONFIRMATION);
        assertThat(dispatcher.dispatchDue()).isEqualTo(1);
        Matcher matcher = Pattern.compile("href=\\\"http://localhost:3000/reservations/([A-Za-z0-9_-]+)\\\"")
                .matcher(accepted.getFirst().htmlBody());
        assertThat(matcher.find()).isTrue();
        String token = matcher.group(1);

        jdbc.update("update reservation_guest_links set expires_at = now() - interval '1 second' "
                + "where reservation_id = ?", reservationId);
        mvc.perform(get("/api/public/reservations/" + token)).andExpect(status().isNotFound());

        assertThat(dispatcher.clearExpiredLinks()).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("select token_ciphertext from reservation_guest_links "
                + "where reservation_id = ?", byte[].class, reservationId)).isNull();
    }

    @Test
    void expiredEmailPayloadFailsAndIsClearedBeforeDelivery() throws Exception {
        Setup setup = setupAroundNow();
        UUID reservationId = UUID.fromString(setup.reservationId());
        cancelOtherMessages(reservationId, MessageType.D2_CONFIRMATION);
        setDue(reservationId, MessageType.D2_CONFIRMATION);
        jdbc.update("update guest_messages set payload_expires_at = now() - interval '1 second' "
                + "where reservation_id = ? and message_type = 'D2_CONFIRMATION'", reservationId);

        assertThat(dispatcher.dispatchDue()).isZero();
        assertThat(statusOf(reservationId, MessageType.D2_CONFIRMATION)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("select encrypted_payload from guest_messages where reservation_id = ? "
                + "and message_type = 'D2_CONFIRMATION'", byte[].class, reservationId)).isNull();
    }

    @Test
    void d4UsesAlreadyIssuedCodesWithoutRegeneratingThem() throws Exception {
        Setup setup = setupAroundNow();
        UUID reservationId = UUID.fromString(setup.reservationId());
        MvcResult issued = mvc.perform(post("/api/reservations/" + reservationId + "/access-code")
                        .header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isCreated()).andReturn();
        String arrival = readField(issued, "arrivalCode");
        String departure = readField(issued, "departureCode");
        String arrivalHmacBefore = jdbc.queryForObject("select arrival_code_hmac from access_codes "
                + "where reservation_id = ? and revoked_at is null", String.class, reservationId);
        String departureHmacBefore = jdbc.queryForObject("select departure_code_hmac from access_codes "
                + "where reservation_id = ? and revoked_at is null", String.class, reservationId);
        cancelOtherMessages(reservationId, MessageType.D4_ACCESS_CODES);
        setDue(reservationId, MessageType.D4_ACCESS_CODES);

        assertThat(dispatcher.dispatchDue()).isEqualTo(1);
        EmailContent delivered = accepted.getFirst();
        assertThat(capture(ARRIVAL_PIN, delivered.htmlBody())).isEqualTo(arrival);
        assertThat(capture(DEPARTURE_PIN, delivered.htmlBody())).isEqualTo(departure);
        assertThat(jdbc.queryForObject("select arrival_code_hmac from access_codes "
                + "where reservation_id = ? and revoked_at is null", String.class, reservationId))
                .isEqualTo(arrivalHmacBefore);
        assertThat(jdbc.queryForObject("select departure_code_hmac from access_codes "
                + "where reservation_id = ? and revoked_at is null", String.class, reservationId))
                .isEqualTo(departureHmacBefore);
        assertThat(jdbc.queryForObject("select count(*) from access_codes where reservation_id = ? "
                + "and revoked_at is null", Integer.class, reservationId)).isEqualTo(1);
    }

    @Test
    void transientSmtpFailureRetriesAndExhaustedAttemptsClearCiphertext() throws Exception {
        Setup setup = setupAroundNow();
        UUID reservationId = UUID.fromString(setup.reservationId());
        cancelOtherMessages(reservationId, MessageType.D2_CONFIRMATION);
        setDue(reservationId, MessageType.D2_CONFIRMATION);
        doThrow(new MailDeliveryException("SMTP_TEMPORARY_FAILURE", true))
                .when(emailSender).send(any(UUID.class), anyString(), any(EmailContent.class));

        dispatcher.dispatchDue();
        assertThat(statusOf(reservationId, MessageType.D2_CONFIRMATION)).isEqualTo("RETRYING");
        assertThat(attemptsOf(reservationId, MessageType.D2_CONFIRMATION)).isEqualTo(1);
        setDue(reservationId, MessageType.D2_CONFIRMATION);
        doAnswer(invocation -> {
            accepted.add(invocation.getArgument(2));
            return null;
        }).when(emailSender).send(any(UUID.class), anyString(), any(EmailContent.class));
        dispatcher.dispatchDue();
        assertThat(statusOf(reservationId, MessageType.D2_CONFIRMATION)).isEqualTo("SENT");
        assertThat(attemptsOf(reservationId, MessageType.D2_CONFIRMATION)).isEqualTo(2);
        assertThat(accepted).hasSize(1);
        assertThat(dispatcher.dispatchDue()).isZero();
        verify(emailSender, times(2)).send(any(UUID.class), anyString(), any(EmailContent.class));

        Setup failing = setupAroundNow();
        UUID failingId = UUID.fromString(failing.reservationId());
        cancelOtherMessages(failingId, MessageType.D2_CONFIRMATION);
        setDue(failingId, MessageType.D2_CONFIRMATION);
        doThrow(new MailDeliveryException("SMTP_TEMPORARY_FAILURE", true))
                .when(emailSender).send(any(UUID.class), anyString(), any(EmailContent.class));
        for (int attempt = 0; attempt < 5; attempt++) {
            setDue(failingId, MessageType.D2_CONFIRMATION);
            dispatcher.dispatchDue();
        }
        assertThat(statusOf(failingId, MessageType.D2_CONFIRMATION)).isEqualTo("FAILED");
        assertThat(attemptsOf(failingId, MessageType.D2_CONFIRMATION)).isEqualTo(5);
        assertThat(jdbc.queryForObject("select encrypted_payload from guest_messages where reservation_id = ? "
                + "and message_type = 'D2_CONFIRMATION'", byte[].class, failingId)).isNull();
    }

    @Test
    void twoConcurrentDispatchersAcceptOneMessageOnly() throws Exception {
        Setup setup = setupAroundNow();
        UUID reservationId = UUID.fromString(setup.reservationId());
        cancelOtherMessages(reservationId, MessageType.D2_CONFIRMATION);
        setDue(reservationId, MessageType.D2_CONFIRMATION);
        CountDownLatch senderEntered = new CountDownLatch(1);
        CountDownLatch releaseSender = new CountDownLatch(1);
        doAnswer(invocation -> {
            senderEntered.countDown();
            assertThat(releaseSender.await(5, TimeUnit.SECONDS)).isTrue();
            accepted.add(invocation.getArgument(2));
            return null;
        }).when(emailSender).send(any(UUID.class), anyString(), any(EmailContent.class));

        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            var first = workers.submit(dispatcher::dispatchDue);
            assertThat(senderEntered.await(5, TimeUnit.SECONDS)).isTrue();
            var second = workers.submit(dispatcher::dispatchDue);
            assertThat(second.get(5, TimeUnit.SECONDS)).isZero();
            releaseSender.countDown();
            first.get(5, TimeUnit.SECONDS);
        } finally {
            releaseSender.countDown();
            workers.shutdownNow();
        }

        verify(emailSender, times(1)).send(any(UUID.class), anyString(), any(EmailContent.class));
        assertThat(statusOf(reservationId, MessageType.D2_CONFIRMATION)).isEqualTo("SENT");
    }

    @Test
    void recoversExpiredProcessingLeaseAfterWorkerRestart() throws Exception {
        Setup setup = setupAroundNow();
        UUID reservationId = UUID.fromString(setup.reservationId());
        cancelOtherMessages(reservationId, MessageType.D2_CONFIRMATION);
        setDue(reservationId, MessageType.D2_CONFIRMATION);
        jdbc.update("update guest_messages set status = 'PROCESSING', attempts = 1, "
                + "processing_started_at = now() - interval '10 minutes' where reservation_id = ? "
                + "and message_type = 'D2_CONFIRMATION'", reservationId);

        assertThat(dispatcher.dispatchDue()).isEqualTo(1);
        assertThat(statusOf(reservationId, MessageType.D2_CONFIRMATION)).isEqualTo("SENT");
        assertThat(attemptsOf(reservationId, MessageType.D2_CONFIRMATION)).isEqualTo(2);
        assertThat(accepted).hasSize(1);
    }

    @Test
    void cancellationRevokesGuestLinkAndCancelsEncryptedMessages() throws Exception {
        Setup setup = setupAroundNow();
        UUID reservationId = UUID.fromString(setup.reservationId());
        assertThat(jdbc.queryForObject("select count(*) from reservation_guest_links where reservation_id = ? "
                + "and token_ciphertext is not null", Integer.class, reservationId)).isEqualTo(1);

        mvc.perform(post("/api/reservations/" + reservationId + "/cancel")
                        .header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isOk());

        //every earlier message is cancelled, only the cancellation email (D7) is left to send
        assertThat(jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                + "and message_type <> 'D7_CANCELLATION' and status <> 'CANCELLED'", Integer.class, reservationId))
                .isZero();
        assertThat(jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                + "and message_type = 'D7_CANCELLATION' and status = 'PENDING'", Integer.class, reservationId))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("select token_ciphertext from reservation_guest_links "
                + "where reservation_id = ?", byte[].class, reservationId)).isNull();
        assertThat(jdbc.queryForObject("select revoked_at from reservation_guest_links "
                + "where reservation_id = ?", java.sql.Timestamp.class, reservationId)).isNotNull();
    }

    @Test
    void reservationUpdateRevokesCodesRotatesGuestLinkAndReschedulesMessages() throws Exception {
        Setup setup = setupAroundNow();
        UUID reservationId = UUID.fromString(setup.reservationId());
        assertThat(issueCode(setup)).matches("\\d{6}");
        String oldTokenHash = jdbc.queryForObject("select token_hash from reservation_guest_links "
                + "where reservation_id = ?", String.class, reservationId);
        Instant newCheckIn = Instant.now().plusSeconds(3 * 24 * 60 * 60);
        Instant newCheckOut = Instant.now().plusSeconds(5 * 24 * 60 * 60);
        String update = objectMapper.writeValueAsString(java.util.Map.of("guestName", "maria popescu",
                "guestEmail", "maria@example.com", "guestCount", 3,
                "checkIn", newCheckIn.toString(), "checkOut", newCheckOut.toString()));

        mvc.perform(put("/api/reservations/" + reservationId)
                        .header("Authorization", "Bearer " + setup.token())
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(update))
                .andExpect(status().isOk());

        assertThat(jdbc.queryForObject("select count(*) from access_codes where reservation_id = ? "
                + "and revoked_at is null", Integer.class, reservationId)).isZero();
        assertThat(jdbc.queryForObject("select token_hash from reservation_guest_links where reservation_id = ?",
                String.class, reservationId)).isNotEqualTo(oldTokenHash);
        assertThat(jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                + "and message_type not like 'D7%' "
                + "and revision < (select max(revision) from guest_messages where reservation_id = ?) "
                + "and status in ('SCHEDULED', 'PENDING', 'RETRYING', 'PROCESSING')", Integer.class,
                reservationId, reservationId)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                + "and revision > 0 and message_type in ('D3_ARRIVAL_INSTRUCTIONS', "
                + "'D4_ACCESS_CODES', 'D5_DEPARTURE_REMINDER')", Integer.class, reservationId))
                .isGreaterThanOrEqualTo(3);
        //the change email replaces the confirmation, which is not sent again
        assertThat(jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                + "and revision > 0 and message_type = 'D2_CONFIRMATION'", Integer.class, reservationId)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                + "and message_type = 'D7_RESERVATION_CHANGED'", Integer.class, reservationId)).isEqualTo(1);
    }

    @Test
    void anotherOwnerCannotReadTemplateOrMessageHistory() throws Exception {
        Setup ownerA = setupAroundNow();
        Setup ownerB = setupAroundNow();
        String templateBody = "<p>{{guestName}}</p><a href=\"{{reservationLink}}\">view</a>";
        String templateJson = objectMapper.writeValueAsString(java.util.Map.of(
                "type", "D2_CONFIRMATION", "subjectTemplate", "Booking for {{guestName}}",
                "bodyTemplate", templateBody));
        MvcResult created = mvc.perform(post("/api/message-templates")
                        .header("Authorization", "Bearer " + ownerA.token())
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(templateJson))
                .andExpect(status().isCreated()).andReturn();
        UUID templateId = UUID.fromString(objectMapper.readTree(created.getResponse().getContentAsString())
                .get("id").asText());
        UUID messageId = jdbc.queryForObject("select id from guest_messages where reservation_id = ? "
                + "and message_type = 'D2_CONFIRMATION'", UUID.class, UUID.fromString(ownerA.reservationId()));

        MvcResult templatesForOwnerB = mvc.perform(get("/api/message-templates")
                        .header("Authorization", "Bearer " + ownerB.token()))
                .andExpect(status().isOk()).andReturn();
        assertThat(templatesForOwnerB.getResponse().getContentAsString()).doesNotContain(templateId.toString());
        mvc.perform(get("/api/messages/" + messageId).header("Authorization", "Bearer " + ownerB.token()))
                .andExpect(status().isNotFound());
    }

    private void cancelOtherMessages(UUID reservationId, MessageType keep) {
        jdbc.update("""
                update guest_messages set status = 'CANCELLED', encrypted_payload = null,
                    nonce = null, encryption_key_id = null, payload_expires_at = null
                where reservation_id = ? and message_type <> ? and status in ('SCHEDULED', 'PENDING', 'RETRYING')
                """, reservationId, keep.name());
    }

    private void setDue(UUID reservationId, MessageType type) {
        jdbc.update("""
                update guest_messages set status = 'PENDING', scheduled_at = now() - interval '1 second',
                    next_attempt_at = now() - interval '1 second', processing_started_at = null
                where reservation_id = ? and message_type = ? and status in ('SCHEDULED', 'PENDING', 'RETRYING')
                """, reservationId, type.name());
    }

    private String statusOf(UUID reservationId, MessageType type) {
        return jdbc.queryForObject("select status from guest_messages where reservation_id = ? and message_type = ? "
                + "order by revision desc limit 1", String.class, reservationId, type.name());
    }

    private int attemptsOf(UUID reservationId, MessageType type) {
        return jdbc.queryForObject("select attempts from guest_messages where reservation_id = ? and message_type = ? "
                + "order by revision desc limit 1", Integer.class, reservationId, type.name());
    }

    private String capture(Pattern pattern, String body) {
        Matcher matcher = pattern.matcher(body);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private static String newMessageKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }
}
