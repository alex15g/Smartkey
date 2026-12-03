package com.smartkey.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.smartkey.device.DeviceTestSupport;
import com.smartkey.messaging.domain.EmailContent;
import com.smartkey.messaging.service.GuestMessageDispatcher;
import com.smartkey.messaging.service.PaymentReminderService;
import com.smartkey.messaging.smtp.EmailSender;

class Fn12GuestMessagesIntegrationTest extends DeviceTestSupport {

    private static final String MESSAGE_KEY = newMessageKey();
    private static final String PRICING = """
            {"currency":"RON","baseNightPrice":200,"weekendNightPrice":250,"cleaningFee":100,
             "extraGuestFee":30,"includedGuests":2,"minNights":1,"longStayNights":5,
             "longStayDiscountPercent":10}
            """;
    private static final String CANCELLATION = "D7_CANCELLATION";
    private static final String CHANGED = "D7_RESERVATION_CHANGED";
    private static final String REMINDER = "D7_PAYMENT_REMINDER";

    @Autowired
    private GuestMessageDispatcher dispatcher;

    @Autowired
    private PaymentReminderService reminders;

    @MockitoBean
    private EmailSender emailSender;

    private final Map<UUID, EmailContent> sent = new HashMap<>();

    private record Stay(String token, UUID reservationId) {
    }

    private record Booking(Stay stay, String guestToken) {
    }

    @DynamicPropertySource
    static void messagingProperties(DynamicPropertyRegistry registry) {
        registry.add("smartkey.messaging.encryption-key", () -> MESSAGE_KEY);
        registry.add("smartkey.messaging.encryption-key-id", () -> "test-runtime-key");
        registry.add("smartkey.messaging.timezone", () -> "UTC");
    }

    @BeforeEach
    void configureMockSender() {
        jdbc.update("update guest_messages set status = 'CANCELLED', encryption_key_id = null, nonce = null, "
                + "encrypted_payload = null, payload_expires_at = null "
                + "where status in ('SCHEDULED', 'PENDING', 'RETRYING', 'PROCESSING')");
        sent.clear();
        reset(emailSender);
        when(emailSender.isConfigured()).thenReturn(true);
        doAnswer(invocation -> {
            sent.put(invocation.getArgument(0), invocation.getArgument(2));
            return null;
        }).when(emailSender).send(any(UUID.class), anyString(), any(EmailContent.class));
    }

    @Test
    void ownerCancellationSendsOneEmailWithoutLinkAndStopsOtherMessages() throws Exception {
        Stay stay = pricedStay(20, 22);

        mvc.perform(post("/api/reservations/" + stay.reservationId() + "/cancel")
                        .header("Authorization", "Bearer " + stay.token()))
                .andExpect(status().isOk());

        assertThat(count(stay, CANCELLATION)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                + "and message_type <> ? and status in ('SCHEDULED', 'PENDING', 'RETRYING', 'PROCESSING')",
                Integer.class, stay.reservationId(), CANCELLATION)).isZero();
        dispatcher.dispatchDue();
        EmailContent email = sent.get(messageId(stay, CANCELLATION));
        assertThat(email.subject()).containsIgnoringCase("cancelled");
        assertThat(email.htmlBody()).contains("has been cancelled").doesNotContain("/reservations/");
        assertThat(statusOf(stay,CANCELLATION)).isEqualTo("SENT");
        assertThat(jdbc.queryForObject("select encrypted_payload from guest_messages where id = ?", byte[].class,
                messageId(stay, CANCELLATION))).isNull();
    }

    @Test
    void rejectedRequestGetsNoCancellationEmail() throws Exception {
        Stay stay = publicBooking().stay();

        mvc.perform(post("/api/reservations/" + stay.reservationId() + "/reject")
                        .header("Authorization", "Bearer " + stay.token())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"dates not available\"}"))
                .andExpect(status().isOk());

        assertThat(count(stay, CANCELLATION)).isZero();
    }

    @Test
    void guestCancellationSendsOneCancellationEmail() throws Exception {
        Booking booking = publicBooking();

        mvc.perform(post("/api/public/reservations/" + booking.guestToken() + "/cancel"))
                .andExpect(status().is2xxSuccessful());

        assertThat(count(booking.stay(), CANCELLATION)).isEqualTo(1);
    }

    @Test
    void nameOnlyEditSendsNothingAndADateEditSendsOneChangeEmailWithoutAnotherConfirmation() throws Exception {
        Stay stay = pricedStay(20, 22);
        Instant checkIn = storedInstant(stay, "check_in_at");
        Instant checkOut = storedInstant(stay, "check_out_at");

        update(stay, "Ana Pop", 2, checkIn, checkOut).andExpect(status().isOk());
        assertThat(count(stay, CHANGED)).isZero();

        update(stay, "Ana Pop", 2, checkIn.plus(1, ChronoUnit.DAYS), checkOut.plus(1, ChronoUnit.DAYS))
                .andExpect(status().isOk());
        //a second quick edit replaces the change email that was not sent yet
        update(stay, "Ana Pop", 2, checkIn.plus(2, ChronoUnit.DAYS), checkOut.plus(2, ChronoUnit.DAYS))
                .andExpect(status().isOk());

        assertThat(count(stay, CHANGED)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                + "and message_type = ? and status = 'PENDING'", Integer.class, stay.reservationId(), CHANGED))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                + "and message_type = 'D2_CONFIRMATION' and revision > 0", Integer.class, stay.reservationId()))
                .isZero();
        dispatcher.dispatchDue();
        long changeEmails = jdbc.queryForList("select id from guest_messages where reservation_id = ? "
                + "and message_type = ? and status = 'SENT'", UUID.class, stay.reservationId(), CHANGED).size();
        assertThat(changeEmails).isEqualTo(1);
        EmailContent email = sent.get(messageId(stay, CHANGED));
        assertThat(email.htmlBody()).contains("RON").contains("/reservations/");
    }

    @Test
    void aManualPriceChangeSendsOneEmailAndTheSamePriceSendsNone() throws Exception {
        Stay stay = pricedStay(20, 22);

        price(stay, "300.00").andExpect(status().isOk());
        price(stay, "300.00").andExpect(status().isOk());

        assertThat(count(stay, CHANGED)).isEqualTo(1);
        dispatcher.dispatchDue();
        assertThat(sent.get(messageId(stay, CHANGED)).htmlBody()).contains("300.00 RON");
    }

    //r15: a guest count edit keeps the link the guest already has, new dates give a fresh link
    @Test
    void editingAPendingRequestSendsAChangeEmailWithALinkThatIsFreshOnlyForNewDates() throws Exception {
        Stay stay = publicBooking().stay();
        String oldHash = linkHash(stay);
        Instant checkIn = storedInstant(stay, "check_in_at");
        Instant checkOut = storedInstant(stay, "check_out_at");

        update(stay, "Test Guest", 3, checkIn, checkOut).andExpect(status().isOk());

        assertThat(count(stay, CHANGED)).isEqualTo(1);
        dispatcher.dispatchDue();
        assertThat(sent.get(messageId(stay, CHANGED)).htmlBody()).contains("/reservations/");
        assertThat(linkHash(stay)).isEqualTo(oldHash);

        update(stay, "Test Guest", 3, checkIn.plus(1, ChronoUnit.DAYS), checkOut.plus(1, ChronoUnit.DAYS))
                .andExpect(status().isOk());

        assertThat(count(stay, CHANGED)).isEqualTo(2);
        assertThat(linkHash(stay)).isNotEqualTo(oldHash);
    }

    private String linkHash(Stay stay) {
        return jdbc.queryForObject("select token_hash from reservation_guest_links where reservation_id = ?",
                String.class, stay.reservationId());
    }

    @Test
    void depositReminderIsSentOnceEvenWhenTheSchedulerRunsRepeatedly() throws Exception {
        Stay stay = pricedStay(30, 32);
        Instant dueAt = Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        terms(stay, "100", dueAt, Instant.now().plus(20, ChronoUnit.DAYS)).andExpect(status().isOk());

        reminders.scheduleDue();
        reminders.scheduleDue();
        reminders.scheduleDue();

        assertThat(count(stay, REMINDER)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select revision from guest_messages where reservation_id = ? "
                + "and message_type = ?", Integer.class, stay.reservationId(), REMINDER)).isZero();
        dispatcher.dispatchDue();
        EmailContent email = sent.get(messageId(stay, REMINDER));
        assertThat(email.htmlBody()).contains("100.00 RON").contains(dueAt.atZone(ZoneOffset.UTC).toLocalDate()
                .toString()).doesNotContain("PIN");
        assertThat(statusOf(stay,REMINDER)).isEqualTo("SENT");
        reminders.scheduleDue();
        assertThat(count(stay, REMINDER)).isEqualTo(1);
    }

    @Test
    void balanceReminderIsIndependentAndAnOverdueDepositStillGetsOne() throws Exception {
        Stay stay = pricedStay(30, 32);
        terms(stay, "100", Instant.now().minus(2, ChronoUnit.DAYS), Instant.now().plus(1, ChronoUnit.DAYS))
                .andExpect(status().isOk());

        reminders.scheduleDue();
        reminders.scheduleDue();

        assertThat(jdbc.queryForList("select revision from guest_messages where reservation_id = ? "
                + "and message_type = ? order by revision", Integer.class, stay.reservationId(), REMINDER))
                .containsExactly(0, 1);
    }

    @Test
    void noReminderForPaidFarOffOrCancelledReservations() throws Exception {
        Stay paid = pricedStay(30, 32);
        terms(paid, "100", Instant.now().plus(1, ChronoUnit.DAYS), Instant.now().plus(20, ChronoUnit.DAYS))
                .andExpect(status().isOk());
        pay(paid, "100");
        Stay farOff = pricedStay(30, 32);
        terms(farOff, "100", Instant.now().plus(10, ChronoUnit.DAYS), Instant.now().plus(20, ChronoUnit.DAYS))
                .andExpect(status().isOk());
        Stay cancelled = pricedStay(30, 32);
        terms(cancelled, "100", Instant.now().plus(1, ChronoUnit.DAYS), Instant.now().plus(20, ChronoUnit.DAYS))
                .andExpect(status().isOk());
        mvc.perform(post("/api/reservations/" + cancelled.reservationId() + "/cancel")
                        .header("Authorization", "Bearer " + cancelled.token()))
                .andExpect(status().isOk());

        reminders.scheduleDue();

        assertThat(count(paid, REMINDER)).isZero();
        assertThat(count(farOff, REMINDER)).isZero();
        assertThat(count(cancelled, REMINDER)).isZero();
    }

    @Test
    void anEditKeepsAWaitingReminderAndACancellationStopsIt() throws Exception {
        Stay stay = pricedStay(30, 32);
        terms(stay, "100", Instant.now().plus(1, ChronoUnit.DAYS), Instant.now().plus(20, ChronoUnit.DAYS))
                .andExpect(status().isOk());
        reminders.scheduleDue();
        Instant checkIn = storedInstant(stay, "check_in_at");
        Instant checkOut = storedInstant(stay, "check_out_at");

        update(stay, "Ana Pop", 2, checkIn.plus(1, ChronoUnit.DAYS), checkOut.plus(1, ChronoUnit.DAYS))
                .andExpect(status().isOk());
        assertThat(statusOf(stay,REMINDER)).isEqualTo("PENDING");

        mvc.perform(post("/api/reservations/" + stay.reservationId() + "/cancel")
                        .header("Authorization", "Bearer " + stay.token()))
                .andExpect(status().isOk());
        assertThat(statusOf(stay,REMINDER)).isEqualTo("CANCELLED");
        assertThat(count(stay, CANCELLATION)).isEqualTo(1);
    }

    private Stay pricedStay(int checkInDays, int checkOutDays) throws Exception {
        String token = createVerifiedOwnerToken();
        String cabinId = createCabin(token);
        mvc.perform(put("/api/cabins/" + cabinId + "/pricing").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(PRICING))
                .andExpect(status().isOk());
        Instant now = Instant.now();
        String reservationId = createReservation(token, cabinId, now.plus(checkInDays, ChronoUnit.DAYS),
                now.plus(checkOutDays, ChronoUnit.DAYS));
        return new Stay(token, UUID.fromString(reservationId));
    }

    //a public booking creates a pending request and a guest link
    private Booking publicBooking() throws Exception {
        String ownerToken = createVerifiedOwnerToken();
        String slug = publishProperty(ownerToken);
        String cabinId = createCabin(ownerToken);
        Instant base = Instant.now();
        String body = publicReservationBody(slug, cabinId, "guest-" + UUID.randomUUID() + "@example.com",
                base.plus(40, ChronoUnit.DAYS), base.plus(42, ChronoUnit.DAYS));
        MvcResult result = mvc.perform(post("/api/public/properties/" + slug + "/reservations")
                        .header("Idempotency-Key", "fn12-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn();
        String url = readField(result, "guestReservationUrl");
        return new Booking(new Stay(ownerToken, UUID.fromString(readField(result, "id"))),
                url.substring(url.lastIndexOf('/') + 1));
    }

    private ResultActions update(Stay stay, String guestName, int guestCount, Instant checkIn, Instant checkOut)
            throws Exception {
        //the stored email is kept, so these edits never count as a new guest address (r15)
        String guestEmail = jdbc.queryForObject("select guest_email from reservations where id = ?", String.class,
                stay.reservationId());
        return mvc.perform(put("/api/reservations/" + stay.reservationId())
                .header("Authorization", "Bearer " + stay.token()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"guestName\":\"" + guestName + "\",\"guestEmail\":\"" + guestEmail + "\",\"guestCount\":"
                        + guestCount + ",\"checkIn\":\"" + checkIn + "\",\"checkOut\":\"" + checkOut + "\"}"));
    }

    private ResultActions price(Stay stay, String total) throws Exception {
        return mvc.perform(put("/api/reservations/" + stay.reservationId() + "/payments/price")
                .header("Authorization", "Bearer " + stay.token()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"totalPrice\":" + total + "}"));
    }

    private ResultActions terms(Stay stay, String deposit, Instant depositDueAt, Instant balanceDueAt)
            throws Exception {
        return mvc.perform(put("/api/reservations/" + stay.reservationId() + "/payments/terms")
                .header("Authorization", "Bearer " + stay.token()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"depositAmount\":" + deposit + ",\"depositDueAt\":\""
                        + depositDueAt.truncatedTo(ChronoUnit.SECONDS) + "\",\"balanceDueAt\":\""
                        + balanceDueAt.truncatedTo(ChronoUnit.SECONDS) + "\"}"));
    }

    private void pay(Stay stay, String amount) throws Exception {
        mvc.perform(post("/api/reservations/" + stay.reservationId() + "/payments")
                        .header("Authorization", "Bearer " + stay.token()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":" + amount + ",\"method\":\"CASH\",\"receivedAt\":\"2027-03-01T10:00:00Z\"}"))
                .andExpect(status().isOk());
    }

    private int count(Stay stay, String type) {
        return jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? and message_type = ?",
                Integer.class, stay.reservationId(), type);
    }

    private String statusOf(Stay stay, String type) {
        return jdbc.queryForObject("select status from guest_messages where reservation_id = ? and message_type = ? "
                + "order by revision desc limit 1", String.class, stay.reservationId(), type);
    }

    private UUID messageId(Stay stay, String type) {
        return jdbc.queryForObject("select id from guest_messages where reservation_id = ? and message_type = ? "
                + "and status = 'SENT' order by revision desc limit 1", UUID.class, stay.reservationId(), type);
    }

    private Instant storedInstant(Stay stay, String column) {
        return jdbc.queryForObject("select " + column + " from reservations where id = ?", java.sql.Timestamp.class,
                stay.reservationId()).toInstant();
    }

    private static String newMessageKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }
}
