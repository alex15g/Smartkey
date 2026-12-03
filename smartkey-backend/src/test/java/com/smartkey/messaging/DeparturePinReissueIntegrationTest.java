package com.smartkey.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;

import com.smartkey.device.DeviceTestSupport;
import com.smartkey.messaging.domain.EmailContent;
import com.smartkey.messaging.service.GuestMessageDispatcher;
import com.smartkey.messaging.smtp.EmailSender;

//r6: reissuing the codes after check-in sends the guest only the new departure pin
@ExtendWith(OutputCaptureExtension.class)
class DeparturePinReissueIntegrationTest extends DeviceTestSupport {

    private static final ZoneId ZONE = ZoneId.of("Europe/Bucharest");
    private static final DateTimeFormatter EMAIL_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z");
    private static final String MESSAGE_KEY = newMessageKey();
    private static final String DEPARTURE_PIN = "D4A_DEPARTURE_PIN";

    @Autowired
    private GuestMessageDispatcher dispatcher;

    @MockitoBean
    private EmailSender emailSender;

    private final Map<UUID, EmailContent> sent = new HashMap<>();
    private String cabinId;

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
    void reissueAfterCheckInSendsOneMessageWithOnlyTheNewDeparturePin(CapturedOutput output) throws Exception {
        String token = ownerToken();
        UUID id = stay(token);
        String arrivalPin = issue(token, id).arrival();
        setStatus(id, "CHECKED_IN");

        Pins reissued = issue(token, id);
        dispatcher.dispatchDue();

        assertThat(reissued.arrival()).isNull();
        List<UUID> messages = messageIds(id, DEPARTURE_PIN);
        assertThat(messages).hasSize(1);
        EmailContent email = sent.get(messages.get(0));
        assertThat(email.subject()).isEqualTo(subjectFor(id));
        assertThat(email.htmlBody()).contains(reissued.departure()).doesNotContain(arrivalPin)
                .doesNotContain("Arrival PIN")
                .contains(window(id, "departure_from")).contains(window(id, "departure_until"));
        assertNoPinLeaks(id, output, arrivalPin, reissued.departure());
    }

    @Test
    void reissueWhileOverdueSendsOneMessageWithOnlyTheNewDeparturePin() throws Exception {
        String token = ownerToken();
        UUID id = stay(token);
        String arrivalPin = issue(token, id).arrival();
        setStatus(id, "OVERDUE");

        Pins reissued = issue(token, id);
        dispatcher.dispatchDue();

        List<UUID> messages = messageIds(id, DEPARTURE_PIN);
        assertThat(messages).hasSize(1);
        assertThat(sent.get(messages.get(0)).htmlBody()).contains(reissued.departure()).doesNotContain(arrivalPin);
    }

    @Test
    void aSecondReissueReplacesAnUnsentDeparturePinMessage() throws Exception {
        String token = ownerToken();
        UUID id = stay(token);
        issue(token, id);
        setStatus(id, "CHECKED_IN");

        issue(token, id);
        Pins latest = issue(token, id);
        dispatcher.dispatchDue();

        assertThat(jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                + "and message_type = ? and status = 'CANCELLED'", Integer.class, id, DEPARTURE_PIN)).isEqualTo(1);
        List<UUID> messages = messageIds(id, DEPARTURE_PIN);
        assertThat(messages).hasSize(1);
        assertThat(sent.get(messages.get(0)).htmlBody()).contains(latest.departure());
    }

    @Test
    void reissueInConfirmedKeepsTheBothPinsMessage() throws Exception {
        String token = ownerToken();
        UUID id = stay(token);

        issue(token, id);

        assertThat(messageIds(id, DEPARTURE_PIN)).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                + "and message_type = 'D4_ACCESS_CODES' and codes_prepared = true "
                + "and status in ('SCHEDULED', 'PENDING')", Integer.class, id)).isEqualTo(1);
    }

    @Test
    void aFailedDeliveryIsReportedToTheOwnerAndTheReissueStillWorks() throws Exception {
        String token = ownerToken();
        UUID id = stay(token);
        issue(token, id);
        setStatus(id, "CHECKED_IN");
        when(emailSender.isConfigured()).thenReturn(false);

        Pins reissued = issue(token, id);
        dispatcher.dispatchDue();

        assertThat(reissued.departure()).isNotBlank();
        assertThat(jdbc.queryForObject("select status from guest_messages where reservation_id = ? "
                + "and message_type = ?", String.class, id, DEPARTURE_PIN)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("select count(*) from owner_notifications where source_id = ? "
                + "and category = 'GUEST_MESSAGE_FAILED'", Integer.class,
                messageIds(id, DEPARTURE_PIN).get(0))).isEqualTo(1);
        assertThat(sent.keySet()).doesNotContainAnyElementsOf(messageIds(id, DEPARTURE_PIN));
    }

    private void assertNoPinLeaks(UUID id, CapturedOutput output, String... pins) {
        String stored = jdbc.queryForList("select g::text from guest_messages g where g.reservation_id = ?",
                String.class, id).toString();
        List<byte[]> payloads = jdbc.queryForList("select encrypted_payload from guest_messages "
                + "where reservation_id = ? and encrypted_payload is not null", byte[].class, id);
        for (String pin : pins) {
            assertThat(output.getAll()).doesNotContain(pin);
            assertThat(stored).doesNotContain(pin);
            payloads.forEach(payload -> assertThat(Base64.getEncoder().encodeToString(payload)).doesNotContain(pin));
        }
    }

    private String subjectFor(UUID id) {
        String cabin = jdbc.queryForObject("select c.name from reservations r join cabins c on c.id = r.cabin_id "
                + "where r.id = ?", String.class, id);
        return "New departure PIN for " + cabin;
    }

    private String window(UUID id, String column) {
        Instant value = jdbc.queryForObject("select " + column + " from access_codes where reservation_id = ? "
                + "and revoked_at is null", Timestamp.class, id).toInstant();
        //r12: guest emails show times in the property zone, not in the global messaging zone
        return EMAIL_DATE.format(value.atZone(ZONE));
    }

    private List<UUID> messageIds(UUID id, String type) {
        return jdbc.queryForList("select id from guest_messages where reservation_id = ? and message_type = ? "
                + "and status <> 'CANCELLED'", UUID.class, id, type);
    }

    private void setStatus(UUID id, String status) {
        jdbc.update("update reservations set status = ? where id = ?", status, id);
    }

    private String ownerToken() throws Exception {
        String token = createVerifiedOwnerToken();
        publishProperty(token);
        cabinId = createCabin(token);
        assignSlot(token, registerBox(token, newDeviceId()), 1, cabinId);
        return token;
    }

    //a manual reservation is confirmed at once, so the stay is created ahead of time
    private UUID stay(String token) throws Exception {
        LocalDate in = LocalDate.now(ZONE).plusDays(20);
        return UUID.fromString(createReservation(token, cabinId,
                in.atTime(15, 0).atZone(ZONE).toInstant(), in.plusDays(2).atTime(11, 0).atZone(ZONE).toInstant()));
    }

    private record Pins(String arrival, String departure) {
    }

    private Pins issue(String token, UUID id) throws Exception {
        MvcResult result = mvc.perform(post("/api/reservations/" + id + "/access-code")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isCreated()).andReturn();
        String body = result.getResponse().getContentAsString();
        String arrival = body.contains("\"arrivalCode\":null") ? null : readField(result, "arrivalCode");
        return new Pins(arrival, readField(result, "departureCode"));
    }

    private static String newMessageKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }
}
