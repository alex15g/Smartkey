package com.smartkey.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

import com.smartkey.device.DeviceTestSupport;
import com.smartkey.messaging.domain.EmailContent;
import com.smartkey.messaging.service.GuestMessageDispatcher;
import com.smartkey.messaging.smtp.EmailSender;

//r15: only new dates or a new guest email replace the pins, the guest link and the arrival messages
//r12: guest emails and the access code email time follow the property zone (Europe/Bucharest here), not utc
class ReservationEditAndTimezoneIntegrationTest extends DeviceTestSupport {

    private static final String MESSAGE_KEY = newMessageKey();
    private static final ZoneId PROPERTY_ZONE = ZoneId.of("Europe/Bucharest");
    private static final DateTimeFormatter EMAIL_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z");

    @Autowired
    private GuestMessageDispatcher dispatcher;

    @MockitoBean
    private EmailSender emailSender;

    private final Map<UUID, EmailContent> sent = new HashMap<>();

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
    void nameOnlyEditKeepsPinsLinkAndMessagesAndSendsNothing() throws Exception {
        Setup setup = futureStay();
        issueCode(setup);
        Snapshot before = snapshot(setup);

        edit(setup, "maria ionescu", "ion@example.com", 2, stored(setup, "check_in_at"), stored(setup, "check_out_at"))
                .andExpect(status().isOk());

        Snapshot after = snapshot(setup);
        assertThat(after.activeCodes()).isEqualTo(1);
        assertThat(after.linkHash()).isEqualTo(before.linkHash());
        assertThat(after.waitingMessages()).isEqualTo(before.waitingMessages());
        assertThat(countOf(setup, "D7_RESERVATION_CHANGED")).isZero();
    }

    @Test
    void guestCountEditSendsTheChangeEmailButKeepsPinsLinkAndArrivalMessages() throws Exception {
        Setup setup = futureStay();
        issueCode(setup);
        Snapshot before = snapshot(setup);

        edit(setup, "ion popescu", "ion@example.com", 3, stored(setup, "check_in_at"), stored(setup, "check_out_at"))
                .andExpect(status().isOk());

        Snapshot after = snapshot(setup);
        assertThat(after.activeCodes()).isEqualTo(1);
        assertThat(after.linkHash()).isEqualTo(before.linkHash());
        assertThat(waitingArrivalMessages(setup))
                .isEqualTo(before.arrivalMessageIds());
        assertThat(countOf(setup, "D7_RESERVATION_CHANGED")).isEqualTo(1);
    }

    @Test
    void emailEditReplacesPinsAndLinkAndPlansTheArrivalMessagesForTheNewAddress() throws Exception {
        Setup setup = futureStay();
        issueCode(setup);
        Snapshot before = snapshot(setup);

        edit(setup, "ion popescu", "ion.nou@example.com", 2, stored(setup, "check_in_at"),
                stored(setup, "check_out_at")).andExpect(status().isOk());

        Snapshot after = snapshot(setup);
        assertThat(after.activeCodes()).isZero();
        assertThat(after.linkHash()).isNotEqualTo(before.linkHash());
        assertThat(jdbc.queryForList("select recipient_email from guest_messages where reservation_id = ? "
                + "and message_type in ('D3_ARRIVAL_INSTRUCTIONS', 'D4_ACCESS_CODES') "
                + "and status in ('SCHEDULED', 'PENDING')", String.class, reservationId(setup)))
                .hasSize(2).containsOnly("ion.nou@example.com");
        assertThat(countOf(setup, "D7_RESERVATION_CHANGED")).isEqualTo(1);
    }

    @Test
    void dateEditReplacesPinsLinkAndArrivalMessages() throws Exception {
        Setup setup = futureStay();
        issueCode(setup);
        Snapshot before = snapshot(setup);

        edit(setup, "ion popescu", "ion@example.com", 2, stored(setup, "check_in_at").plus(1, ChronoUnit.DAYS),
                stored(setup, "check_out_at").plus(1, ChronoUnit.DAYS)).andExpect(status().isOk());

        Snapshot after = snapshot(setup);
        assertThat(after.activeCodes()).isZero();
        assertThat(after.linkHash()).isNotEqualTo(before.linkHash());
        assertThat(waitingArrivalMessages(setup))
                .doesNotContainAnyElementsOf(before.arrivalMessageIds()).hasSize(3);
    }

    @Test
    void accessCodeEmailLeavesAtTheArrivalTimeOfThePropertyZone() throws Exception {
        Setup setup = futureStay();
        Instant checkIn = stored(setup, "check_in_at");

        Instant d4 = jdbc.queryForObject("select scheduled_at from guest_messages where reservation_id = ? "
                + "and message_type = 'D4_ACCESS_CODES' and status = 'SCHEDULED'", Timestamp.class,
                reservationId(setup)).toInstant();

        assertThat(d4).isEqualTo(checkIn.atZone(PROPERTY_ZONE).toLocalDate().atTime(LocalTime.of(9, 0))
                .atZone(PROPERTY_ZONE).toInstant());
    }

    @Test
    void guestEmailShowsTheStayInThePropertyZone() throws Exception {
        Setup setup = futureStay();
        Instant checkIn = stored(setup, "check_in_at");

        dispatcher.dispatchDue();

        UUID confirmation = jdbc.queryForObject("select id from guest_messages where reservation_id = ? "
                + "and message_type = 'D2_CONFIRMATION'", UUID.class, reservationId(setup));
        String body = sent.get(confirmation).htmlBody();
        assertThat(body).contains(EMAIL_TIME.format(checkIn.atZone(PROPERTY_ZONE)))
                .doesNotContain(EMAIL_TIME.format(checkIn.atZone(ZoneOffset.UTC)));
    }

    private record Snapshot(int activeCodes, String linkHash, int waitingMessages, List<UUID> arrivalMessageIds) {
    }

    //a confirmed stay some days ahead at 13:00 utc, so the property and utc differ in the email
    private Setup futureStay() throws Exception {
        Instant checkIn = Instant.now().plus(10, ChronoUnit.DAYS).truncatedTo(ChronoUnit.DAYS).plus(13, ChronoUnit.HOURS);
        //setupStay publishes the property profile with Europe/Bucharest before the reservation is created
        return setupStay(checkIn, checkIn.plus(2, ChronoUnit.DAYS));
    }

    private Snapshot snapshot(Setup setup) {
        UUID id = reservationId(setup);
        return new Snapshot(
                jdbc.queryForObject("select count(*) from access_codes where reservation_id = ? and revoked_at is null",
                        Integer.class, id),
                jdbc.queryForObject("select token_hash from reservation_guest_links where reservation_id = ?",
                        String.class, id),
                jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                        + "and status in ('SCHEDULED', 'PENDING')", Integer.class, id),
                waitingArrivalMessages(setup));
    }

    private List<UUID> waitingArrivalMessages(Setup setup) {
        return jdbc.queryForList("select id from guest_messages where reservation_id = ? and message_type in "
                + "('D3_ARRIVAL_INSTRUCTIONS', 'D4_ACCESS_CODES', 'D5_DEPARTURE_REMINDER') "
                + "and status in ('SCHEDULED', 'PENDING') order by id", UUID.class, reservationId(setup));
    }

    private int countOf(Setup setup, String type) {
        return jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? and message_type = ?",
                Integer.class, reservationId(setup), type);
    }

    private Instant stored(Setup setup, String column) {
        return jdbc.queryForObject("select " + column + " from reservations where id = ?", Timestamp.class,
                reservationId(setup)).toInstant();
    }

    private UUID reservationId(Setup setup) {
        return UUID.fromString(setup.reservationId());
    }

    private ResultActions edit(Setup setup, String name, String email, int guests, Instant checkIn, Instant checkOut)
            throws Exception {
        return mvc.perform(put("/api/reservations/" + setup.reservationId())
                .header("Authorization", "Bearer " + setup.token()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"guestName\":\"" + name + "\",\"guestEmail\":\"" + email + "\",\"guestCount\":"
                        + guests + ",\"checkIn\":\"" + checkIn + "\",\"checkOut\":\"" + checkOut + "\"}"));
    }

    private static String newMessageKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }
}
