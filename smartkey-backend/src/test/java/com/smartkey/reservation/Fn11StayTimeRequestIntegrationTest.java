package com.smartkey.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.smartkey.device.DeviceTestSupport;
import com.smartkey.messaging.domain.EmailContent;
import com.smartkey.messaging.service.GuestMessageDispatcher;
import com.smartkey.messaging.service.GuestReservationLinkService;
import com.smartkey.messaging.smtp.EmailSender;

class Fn11StayTimeRequestIntegrationTest extends DeviceTestSupport {

    private static final ZoneId ZONE = ZoneId.of("Europe/Bucharest");
    private static final String MESSAGE_KEY = newMessageKey();
    private static final String DECISION = "D7_STAY_TIME_DECISION";
    private static final DateTimeFormatter EMAIL_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z");

    @Autowired
    private GuestMessageDispatcher dispatcher;

    @Autowired
    private GuestReservationLinkService links;

    @Autowired
    private PlatformTransactionManager transactions;

    @MockitoBean
    private EmailSender emailSender;

    private final Map<UUID, EmailContent> sent = new HashMap<>();

    private record Owner(String token, String cabinId) {
    }

    @DynamicPropertySource
    static void messagingProperties(DynamicPropertyRegistry registry) {
        registry.add("smartkey.messaging.encryption-key", () -> MESSAGE_KEY);
        registry.add("smartkey.messaging.encryption-key-id", () -> "test-runtime-key");
        registry.add("smartkey.messaging.timezone", () -> "UTC");
        //the tests send more guest requests per minute than the production limit allows
        registry.add("smartkey.rate-limit.guest-link-stay-request-per-ip", () -> "1000");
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
    void lateCheckOutApprovalMovesCheckOutAndWindowsButKeepsTheCodes() throws Exception {
        Owner owner = owner();
        UUID id = confirmedStay(owner, 20, 22);
        String arrivalCode = issueCode(owner, id);
        String guest = guestToken(id);
        Map<String, Object> before = activeCode(id);

        MvcResult created = guestRequest(guest, "LATE_CHECK_OUT", "13:00").andExpect(status().isCreated())
                .andReturn();

        assertThat(created.getResponse().getContentAsString()).doesNotContain(arrivalCode);
        String page = mvc.perform(get("/api/public/reservations/" + guest)).andExpect(status().isOk())
                .andExpect(jsonPath("$.lateCheckOutRequestAllowed").value(false))
                .andExpect(jsonPath("$.earlyCheckInRequestAllowed").value(true))
                .andExpect(jsonPath("$.stayTimeRequests[0].status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        assertThat(page).doesNotContain(arrivalCode);
        mvc.perform(get("/api/stay-time-requests?status=PENDING").header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].reservationId").value(id.toString()))
                .andExpect(jsonPath("$[0].kind").value("LATE_CHECK_OUT"))
                .andExpect(jsonPath("$[0].conflict").value(false));
        //nothing changes before the owner decides
        assertThat(storedInstant(id, "check_out_at")).isEqualTo(at(day(22), 11, 0));
        assertThat(activeCode(id).get("departure_until")).isEqualTo(before.get("departure_until"));

        approve(owner, id).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));

        assertThat(storedInstant(id, "check_out_at")).isEqualTo(at(day(22), 13, 0));
        assertThat(storedInstant(id, "check_in_at")).isEqualTo(at(day(20), 15, 0));
        Map<String, Object> after = activeCode(id);
        assertThat(after.get("id")).isEqualTo(before.get("id"));
        assertThat(after.get("arrival_code_hmac")).isEqualTo(before.get("arrival_code_hmac"));
        assertThat(after.get("departure_code_hmac")).isEqualTo(before.get("departure_code_hmac"));
        assertThat(instant(after, "departure_until")).isEqualTo(instant(before, "departure_until").plus(Duration.ofHours(2)));
        assertThat(instant(after, "arrival_until")).isEqualTo(instant(before, "arrival_until").plus(Duration.ofHours(2)));
        assertThat(instant(after, "arrival_from")).isEqualTo(instant(before, "arrival_from"));
        mvc.perform(get("/api/public/reservations/" + guest)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from owner_audit_log where action = "
                + "'STAY_TIME_REQUEST_APPROVED' and entity_id = ? and detail not like ?", Integer.class, id,
                "%" + arrivalCode + "%")).isEqualTo(1);
        dispatcher.dispatchDue();
        EmailContent email = sent.get(sentDecision(id));
        assertThat(email.htmlBody()).contains("late check-out").contains("approved").doesNotContain(arrivalCode);
    }

    @Test
    void earlyCheckInApprovalMovesTheArrivalWindowAndTheStoredCheckIn() throws Exception {
        Owner owner = owner();
        UUID id = confirmedStay(owner, 20, 22);
        issueCode(owner, id);
        String guest = guestToken(id);
        Map<String, Object> before = activeCode(id);

        guestRequest(guest, "EARLY_CHECK_IN", "10:00").andExpect(status().isCreated());
        approve(owner, id).andExpect(status().isOk());

        assertThat(storedInstant(id, "check_in_at")).isEqualTo(at(day(20), 10, 0));
        Map<String, Object> after = activeCode(id);
        assertThat(instant(after, "arrival_from")).isEqualTo(at(day(20), 10, 0));
        assertThat(instant(after, "departure_from")).isEqualTo(at(day(20), 10, 0));
        assertThat(instant(after, "departure_until")).isEqualTo(instant(before, "departure_until"));
        assertThat(after.get("arrival_code_hmac")).isEqualTo(before.get("arrival_code_hmac"));
    }

    @Test
    void approvalMovesOnlyTheMessagesThatAreStillWaiting() throws Exception {
        Owner owner = owner();
        UUID id = confirmedStay(owner, 20, 22);
        String guest = guestToken(id);

        guestRequest(guest, "EARLY_CHECK_IN", "10:00").andExpect(status().isCreated());
        approve(owner, id).andExpect(status().isOk());
        //r12: the codes email already leaves at 09:00 in the property zone, before the 10:00 arrival, so it stays
        assertThat(waitingTime(id, "D4_ACCESS_CODES")).isEqualTo(at(day(20), 9, 0));

        guestRequest(guest, "LATE_CHECK_OUT", "14:00").andExpect(status().isCreated());
        approve(owner, id).andExpect(status().isOk());
        assertThat(waitingTime(id, "D5_DEPARTURE_REMINDER")).isEqualTo(at(day(22), 14, 0).minus(Duration.ofHours(24)));
    }

    @Test
    void rejectionKeepsTimesAndWindowsAndTellsTheGuestWhy() throws Exception {
        Owner owner = owner();
        UUID id = confirmedStay(owner, 20, 22);
        issueCode(owner, id);
        String guest = guestToken(id);
        Map<String, Object> before = activeCode(id);
        guestRequest(guest, "LATE_CHECK_OUT", "13:00").andExpect(status().isCreated());
        UUID requestId = pendingRequest(id);

        mvc.perform(post(requestPath(id, requestId, "reject")).header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\" \"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(requestPath(id, requestId, "reject")).header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"cleaning needs the time\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));

        assertThat(storedInstant(id, "check_out_at")).isEqualTo(at(day(22), 11, 0));
        assertThat(activeCode(id).get("departure_until")).isEqualTo(before.get("departure_until"));
        mvc.perform(get("/api/public/reservations/" + guest)).andExpect(status().isOk())
                .andExpect(jsonPath("$.lateCheckOutRequestAllowed").value(true))
                .andExpect(jsonPath("$.stayTimeRequests[0].status").value("REJECTED"))
                .andExpect(jsonPath("$.stayTimeRequests[0].decisionReason").value("cleaning needs the time"));
        dispatcher.dispatchDue();
        assertThat(sent.get(sentDecision(id)).htmlBody()).contains("declined");
        approve(owner, id, requestId).andExpect(status().isConflict());
    }

    @Test
    void rejectionSendsOneDecisionEmailWithoutTheOwnerReason() throws Exception {
        Owner owner = owner();
        UUID id = confirmedStay(owner, 20, 22);
        guestRequest(guestToken(id), "EARLY_CHECK_IN", "10:00").andExpect(status().isCreated());

        mvc.perform(post(requestPath(id, pendingRequest(id), "reject")).header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"secret internal note\"}"))
                .andExpect(status().isOk());
        dispatcher.dispatchDue();

        assertThat(decisionMessages(id)).isEqualTo(1);
        EmailContent email = sent.get(sentDecision(id));
        assertThat(email.subject()).isEqualTo("Your early check-in request: declined");
        assertThat(email.htmlBody()).contains("declined").doesNotContain("secret internal note");
    }

    @Test
    void approvalStillSendsTheApprovedDecisionEmail() throws Exception {
        Owner owner = owner();
        UUID id = confirmedStay(owner, 20, 22);
        guestRequest(guestToken(id), "LATE_CHECK_OUT", "13:00").andExpect(status().isCreated());

        approve(owner, id).andExpect(status().isOk());
        dispatcher.dispatchDue();

        assertThat(decisionMessages(id)).isEqualTo(1);
        EmailContent email = sent.get(sentDecision(id));
        assertThat(email.subject()).isEqualTo("Your late check-out request: approved");
        assertThat(email.htmlBody()).contains("approved");
    }

    @Test
    void aRejectionStillWorksWhenTheDecisionEmailCannotBeSent() throws Exception {
        Owner owner = owner();
        UUID id = confirmedStay(owner, 20, 22);
        guestRequest(guestToken(id), "LATE_CHECK_OUT", "13:00").andExpect(status().isCreated());
        when(emailSender.isConfigured()).thenReturn(false);

        mvc.perform(post(requestPath(id, pendingRequest(id), "reject")).header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"not possible\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
        dispatcher.dispatchDue();

        assertThat(jdbc.queryForObject("select status from guest_messages where reservation_id = ? "
                + "and message_type = ?", String.class, id, DECISION)).isEqualTo("FAILED");
        UUID decisionId = jdbc.queryForObject("select id from guest_messages where reservation_id = ? "
                + "and message_type = ?", UUID.class, id, DECISION);
        assertThat(jdbc.queryForObject("select count(*) from owner_notifications where source_id = ? "
                + "and category = 'GUEST_MESSAGE_FAILED'", Integer.class, decisionId)).isEqualTo(1);
        assertThat(sent).doesNotContainKey(decisionId);
    }

    @Test
    void guestRequestsOutsideTheRulesAreRefused() throws Exception {
        Owner owner = owner();
        UUID id = confirmedStay(owner, 20, 22);
        String guest = guestToken(id);

        //wrong direction, too far from the standard time, not a time
        guestRequest(guest, "EARLY_CHECK_IN", "16:00").andExpect(status().isUnprocessableEntity());
        guestRequest(guest, "EARLY_CHECK_IN", "08:59").andExpect(status().isUnprocessableEntity());
        guestRequest(guest, "LATE_CHECK_OUT", "10:00").andExpect(status().isUnprocessableEntity());
        guestRequest(guest, "LATE_CHECK_OUT", "17:01").andExpect(status().isUnprocessableEntity());
        guestRequest(guest, "LATE_CHECK_OUT", "noon").andExpect(status().isBadRequest());
        guestRequest("unknown-token", "LATE_CHECK_OUT", "13:00").andExpect(status().isNotFound());
        //exactly the maximum shift is allowed
        guestRequest(guest, "LATE_CHECK_OUT", "17:00").andExpect(status().isCreated());
        //one pending request per kind
        guestRequest(guest, "LATE_CHECK_OUT", "13:00").andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select count(*) from stay_time_requests where reservation_id = ?",
                Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from owner_notifications where entity_id = ? "
                + "and category = 'STAY_TIME_REQUEST'", Integer.class, id)).isEqualTo(1);
    }

    @Test
    void cancellingTheReservationClosesThePendingRequestAndTheGuestLink() throws Exception {
        Owner owner = owner();
        UUID id = confirmedStay(owner, 20, 22);
        String guest = guestToken(id);
        guestRequest(guest, "LATE_CHECK_OUT", "13:00").andExpect(status().isCreated());

        mvc.perform(post("/api/reservations/" + id + "/cancel").header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"owner decision\"}"))
                .andExpect(status().isOk());

        assertThat(statusOfRequest(id)).isEqualTo("REJECTED");
        guestRequest(guest, "LATE_CHECK_OUT", "13:00").andExpect(status().isNotFound());
    }

    @Test
    void approvalStopsAtAnAdjacentStayAndAcceptsTheExactBoundary() throws Exception {
        Owner owner = owner();
        UUID first = confirmedStay(owner, 20, 22);
        //the next guest arrives at 15:00 on the check-out day
        UUID next = createStay(owner, day(22), day(24));
        String guest = guestToken(first);

        guestRequest(guest, "LATE_CHECK_OUT", "15:01").andExpect(status().isCreated());
        mvc.perform(get("/api/stay-time-requests?status=PENDING").header("Authorization", bearer(owner)))
                .andExpect(jsonPath("$[0].conflict").value(true))
                .andExpect(jsonPath("$[0].neighbourAt").value(at(day(22), 15, 0).toString()));
        approve(owner, first).andExpect(status().isConflict());
        assertThat(storedInstant(first, "check_out_at")).isEqualTo(at(day(22), 11, 0));
        assertThat(statusOfRequest(first)).isEqualTo("PENDING");

        //a new request needs the pending one to be decided first
        mvc.perform(post(requestPath(first, pendingRequest(first), "reject")).header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"next guest arrives\"}"))
                .andExpect(status().isOk());
        guestRequest(guest, "LATE_CHECK_OUT", "15:00").andExpect(status().isCreated());
        approve(owner, first).andExpect(status().isOk());

        assertThat(storedInstant(first, "check_out_at")).isEqualTo(at(day(22), 15, 0));
        assertThat(storedInstant(next, "check_in_at")).isEqualTo(at(day(22), 15, 0));
    }

    @Test
    void calendarBlocksAlsoStopAnEarlyCheckIn() throws Exception {
        Owner owner = owner();
        UUID id = confirmedStay(owner, 20, 22);
        String guest = guestToken(id);
        mvc.perform(post("/api/calendar/blocks/cabins/" + owner.cabinId()).header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"startAt\":\"" + at(day(19), 10, 0) + "\",\"endAt\":\"" + at(day(20), 12, 0)
                                + "\",\"reason\":\"repairs\"}"))
                .andExpect(status().isOk());

        guestRequest(guest, "EARLY_CHECK_IN", "11:00").andExpect(status().isCreated());

        approve(owner, id).andExpect(status().isConflict());
        assertThat(storedInstant(id, "check_in_at")).isEqualTo(at(day(20), 15, 0));
    }

    @Test
    void anotherOwnerSeesNothingAndCannotDecide() throws Exception {
        Owner owner = owner();
        Owner stranger = owner();
        UUID id = confirmedStay(owner, 20, 22);
        guestRequest(guestToken(id), "LATE_CHECK_OUT", "13:00").andExpect(status().isCreated());
        UUID requestId = pendingRequest(id);

        mvc.perform(get("/api/stay-time-requests").header("Authorization", bearer(stranger)))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        approve(stranger, id, requestId).andExpect(status().isNotFound());
        mvc.perform(post(requestPath(id, requestId, "reject")).header("Authorization", bearer(stranger))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"no\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/stay-time-requests")).andExpect(status().isUnauthorized());

        assertThat(statusOfRequest(id)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("select count(*) from owner_audit_log where entity_id = ? "
                + "and action like 'STAY_TIME_REQUEST_%'", Integer.class, id)).isZero();
    }

    @Test
    void editingTheDatesClosesThePendingRequestsButANameEditDoesNot() throws Exception {
        Owner owner = owner();
        UUID id = confirmedStay(owner, 20, 22);
        guestRequest(guestToken(id), "LATE_CHECK_OUT", "13:00").andExpect(status().isCreated());

        update(owner, id, "Ana Pop", at(day(20), 15, 0), at(day(22), 11, 0)).andExpect(status().isOk());
        assertThat(statusOfRequest(id)).isEqualTo("PENDING");

        update(owner, id, "Ana Pop", at(day(21), 15, 0), at(day(23), 11, 0)).andExpect(status().isOk());
        assertThat(statusOfRequest(id)).isEqualTo("REJECTED");
        assertThat(jdbc.queryForObject("select decision_reason from stay_time_requests where reservation_id = ?",
                String.class, id)).contains("dates were changed");
    }

    @Test
    void anAlreadyApprovedExtensionDoesNotBlockANewerRequestOfTheSameKind() throws Exception {
        Owner owner = owner();
        UUID id = confirmedStay(owner, 20, 22);
        String guest = guestToken(id);

        guestRequest(guest, "LATE_CHECK_OUT", "12:00").andExpect(status().isCreated());
        approve(owner, id).andExpect(status().isOk());
        guestRequest(guest, "LATE_CHECK_OUT", "11:30").andExpect(status().isUnprocessableEntity());
        guestRequest(guest, "LATE_CHECK_OUT", "13:00").andExpect(status().isCreated());
        approve(owner, id).andExpect(status().isOk());

        assertThat(storedInstant(id, "check_out_at")).isEqualTo(at(day(22), 13, 0));
    }

    //the reminder text names the check-out, so a waiting reminder must show the approved time, not the old one
    @Test
    void lateCheckOutApprovalGivesTheWaitingDepartureReminderTheNewCheckOutInItsText() throws Exception {
        Owner owner = owner();
        UUID id = confirmedStay(owner, 20, 22);
        String guest = guestToken(id);
        guestRequest(guest, "LATE_CHECK_OUT", "14:00").andExpect(status().isCreated());
        approve(owner, id).andExpect(status().isOk());

        //the reminder is sent only after the codes email, so that one counts as delivered
        jdbc.update("update guest_messages set status = 'SENT' where reservation_id = ? "
                + "and message_type = 'D4_ACCESS_CODES'", id);
        jdbc.update("update guest_messages set status = 'PENDING', scheduled_at = now() - interval '1 second', "
                + "next_attempt_at = now() - interval '1 second' where reservation_id = ? "
                + "and message_type = 'D5_DEPARTURE_REMINDER' and status in ('SCHEDULED', 'PENDING')", id);
        dispatcher.dispatchDue();

        UUID reminder = jdbc.queryForObject("select id from guest_messages where reservation_id = ? "
                + "and message_type = 'D5_DEPARTURE_REMINDER' and status = 'SENT'", UUID.class, id);
        String body = sent.get(reminder).htmlBody();
        assertThat(body).contains(EMAIL_TIME.format(at(day(22), 14, 0).atZone(ZONE)))
                .doesNotContain(EMAIL_TIME.format(at(day(22), 11, 0).atZone(ZONE)));
        //the old reminder was replaced, not kept next to the new one
        assertThat(jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                + "and message_type = 'D5_DEPARTURE_REMINDER' and status not in ('CANCELLED')", Integer.class, id))
                .isEqualTo(1);
    }

    //helpers

    private Owner owner() throws Exception {
        String token = createVerifiedOwnerToken();
        publishProperty(token);
        String cabinId = createCabin(token);
        assignSlot(token, registerBox(token, newDeviceId()), 1, cabinId);
        return new Owner(token, cabinId);
    }

    private UUID confirmedStay(Owner owner, int checkInDays, int checkOutDays) throws Exception {
        return createStay(owner, day(checkInDays), day(checkOutDays));
    }

    //a manual reservation is confirmed at once, 15:00 in and 11:00 out in the property timezone
    private UUID createStay(Owner owner, LocalDate checkIn, LocalDate checkOut) throws Exception {
        return UUID.fromString(createReservation(owner.token(), owner.cabinId(), at(checkIn, 15, 0),
                at(checkOut, 11, 0)));
    }

    private String issueCode(Owner owner, UUID reservationId) throws Exception {
        MvcResult result = mvc.perform(post("/api/reservations/" + reservationId + "/access-code")
                        .header("Authorization", bearer(owner)))
                .andExpect(status().isCreated()).andReturn();
        return readField(result, "arrivalCode");
    }

    private String guestToken(UUID reservationId) {
        String url = new TransactionTemplate(transactions).execute(status -> links.urlFor(reservationId));
        return url.substring(url.lastIndexOf('/') + 1);
    }

    private ResultActions guestRequest(String token, String kind, String time) throws Exception {
        return mvc.perform(post("/api/public/reservations/" + token + "/stay-time-requests")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"" + kind + "\",\"time\":\"" + time + "\"}"));
    }

    private ResultActions approve(Owner owner, UUID reservationId) throws Exception {
        return approve(owner, reservationId, pendingRequest(reservationId));
    }

    private ResultActions approve(Owner owner, UUID reservationId, UUID requestId) throws Exception {
        return mvc.perform(post(requestPath(reservationId, requestId, "approve"))
                .header("Authorization", bearer(owner)));
    }

    private ResultActions update(Owner owner, UUID id, String name, Instant checkIn, Instant checkOut)
            throws Exception {
        return mvc.perform(put("/api/reservations/" + id).header("Authorization", bearer(owner))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"guestName\":\"" + name + "\",\"guestEmail\":\"ion@example.com\",\"guestCount\":2,"
                        + "\"checkIn\":\"" + checkIn + "\",\"checkOut\":\"" + checkOut + "\"}"));
    }

    private static String requestPath(UUID reservationId, UUID requestId, String action) {
        return "/api/reservations/" + reservationId + "/stay-time-requests/" + requestId + "/" + action;
    }

    private static String bearer(Owner owner) {
        return "Bearer " + owner.token();
    }

    private UUID pendingRequest(UUID reservationId) {
        return jdbc.queryForObject("select id from stay_time_requests where reservation_id = ? "
                + "and status = 'PENDING'", UUID.class, reservationId);
    }

    private String statusOfRequest(UUID reservationId) {
        return jdbc.queryForObject("select status from stay_time_requests where reservation_id = ? "
                + "order by created_at desc limit 1", String.class, reservationId);
    }

    private Map<String, Object> activeCode(UUID reservationId) {
        return jdbc.queryForMap("select * from access_codes where reservation_id = ? and revoked_at is null",
                reservationId);
    }

    private static Instant instant(Map<String, Object> row, String column) {
        return ((Timestamp) row.get(column)).toInstant();
    }

    private Instant storedInstant(UUID reservationId, String column) {
        return jdbc.queryForObject("select " + column + " from reservations where id = ?", Timestamp.class,
                reservationId).toInstant();
    }

    private Instant waitingTime(UUID reservationId, String type) {
        return jdbc.queryForObject("select scheduled_at from guest_messages where reservation_id = ? "
                + "and message_type = ? and status in ('SCHEDULED', 'PENDING') order by revision desc limit 1",
                Timestamp.class, reservationId, type).toInstant();
    }

    private UUID sentDecision(UUID reservationId) {
        return jdbc.queryForObject("select id from guest_messages where reservation_id = ? and message_type = ? "
                + "and status = 'SENT' order by revision desc limit 1", UUID.class, reservationId, DECISION);
    }

    private int decisionMessages(UUID reservationId) {
        return jdbc.queryForObject("select count(*) from guest_messages where reservation_id = ? "
                + "and message_type = ?", Integer.class, reservationId, DECISION);
    }

    private static LocalDate day(int daysFromNow) {
        return LocalDate.now(ZONE).plusDays(daysFromNow);
    }

    private static Instant at(LocalDate date, int hour, int minute) {
        return date.atTime(hour, minute).atZone(ZONE).toInstant();
    }

    private static String newMessageKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }
}
