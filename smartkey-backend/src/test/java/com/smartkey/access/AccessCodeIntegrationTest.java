package com.smartkey.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.context.ActiveProfiles;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartkey.access.domain.AccessDecision;
import com.smartkey.access.domain.AccessOutcome;
import com.smartkey.access.service.AccessVerificationService;
import com.smartkey.access.service.AccessCodeService;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.protocol.EventMessage;
import com.smartkey.device.service.DeviceEventService;
import com.smartkey.reservation.service.ReservationService;
import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.support.PostgresTestBase;

@AutoConfigureMockMvc
@ActiveProfiles("development")
class AccessCodeIntegrationTest extends PostgresTestBase {

    private static final String DEVICE_KEY = "test-device-key";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AccessVerificationService verification;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ReservationService reservations;

    @Autowired
    private AccessCodeService accessCodes;

    @Autowired
    private DeviceEventService deviceEvents;

    @Test
    void arrivalPinOpensAgainUntilTheStayIsCheckedIn() throws Exception {
        Setup setup = confirmedStayAroundNow();
        String code = issueCode(setup.token(), setup.reservationId());

        verify(setup.cabinId(), code, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("GRANTED"))
                .andExpect(jsonPath("$.phase").value("ARRIVAL"));
        //the arrival pin is used up by the check-in, not by the opening
        verify(setup.cabinId(), code, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("GRANTED"));

        assertThat(reservations.markCheckedIn(UUID.fromString(setup.cabinId()), Instant.now())).isTrue();
        verify(setup.cabinId(), code, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("DENIED"));
    }

    @Test
    void departureCodeRequiresPhysicalCheckInThenWorksBeforeItsOldLeadTime() throws Exception {
        Instant checkOut = Instant.now().plus(3, ChronoUnit.HOURS);
        Setup setup = confirmedStay(Instant.now().minus(1, ChronoUnit.DAYS), checkOut);
        String code = issueDepartureCode(setup.token(), setup.reservationId());

        verify(setup.cabinId(), code, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("DENIED"));
        //the physical check-in itself (opening, key removed, door closed) is covered by the device tests
        assertThat(reservations.markCheckedIn(UUID.fromString(setup.cabinId()), Instant.now())).isTrue();
        assertThat(reservations.get(UUID.fromString(setup.reservationId())).getStatus())
                .isEqualTo(com.smartkey.reservation.domain.ReservationStatus.CHECKED_IN);
        verify(setup.cabinId(), code, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("GRANTED"))
                .andExpect(jsonPath("$.phase").value("DEPARTURE"));
        verify(setup.cabinId(), code, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("DENIED"));
    }

    @Test
    void checkedInReissueReturnsNullArrivalAndValidDeparture() throws Exception {
        Setup setup = confirmedStay(Instant.now().minus(1, ChronoUnit.DAYS), Instant.now().plus(30, ChronoUnit.MINUTES));
        assertThat(reservations.markCheckedIn(UUID.fromString(setup.cabinId()), Instant.now())).isTrue();

        MvcResult result = issue(setup.token(), setup.reservationId()).andExpect(status().isCreated())
                .andExpect(jsonPath("$.arrivalCode").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.departureCode").isString()).andReturn();
        String departureCode = readField(result, "departureCode");
        assertThat(departureCode).matches("\\d{6}");
        verify(setup.cabinId(), departureCode, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("GRANTED"))
                .andExpect(jsonPath("$.phase").value("DEPARTURE"));
    }

    @Test
    void ownerCanReissueTheDepartureCodeForAnOverdueStayThatStillNeedsAccess() throws Exception {
        Setup setup = confirmedStay(Instant.now().minus(2, ChronoUnit.DAYS), Instant.now().minus(30, ChronoUnit.MINUTES));
        UUID cabinId = UUID.fromString(setup.cabinId());
        assertThat(reservations.markCheckedIn(cabinId, Instant.now().minus(1, ChronoUnit.DAYS))).isTrue();
        //other tests may leave overdue stays in the shared database, so check only this reservation
        assertThat(reservations.markOverdue(Instant.now())).isGreaterThanOrEqualTo(1);
        assertThat(reservations.get(UUID.fromString(setup.reservationId())).getStatus())
                .isEqualTo(com.smartkey.reservation.domain.ReservationStatus.OVERDUE);

        MvcResult issued = issue(setup.token(), setup.reservationId()).andExpect(status().isCreated())
                .andExpect(jsonPath("$.arrivalCode").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.departureCode").isString()).andReturn();
        String departureCode = readField(issued, "departureCode");

        verify(setup.cabinId(), departureCode, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("GRANTED"))
                .andExpect(jsonPath("$.phase").value("DEPARTURE"));
    }

    @Test
    void issuedCodesHaveDistinctWindowsThatCanOverlap() throws Exception {
        Instant checkIn = Instant.now().minus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
        Instant checkOut = Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        Setup setup = confirmedStay(checkIn, checkOut);

        MvcResult result = issue(setup.token(), setup.reservationId()).andExpect(status().isCreated()).andReturn();
        String arrivalCode = readField(result, "arrivalCode");
        String departureCode = readField(result, "departureCode");
        assertThat(arrivalCode).matches("\\d{6}").isNotEqualTo(departureCode);
        assertThat(departureCode).matches("\\d{6}");
        var hashes = jdbc.queryForMap("select arrival_code_hmac, departure_code_hmac from access_codes where reservation_id = ?",
                UUID.fromString(setup.reservationId()));
        assertThat(hashes.get("arrival_code_hmac")).isNotEqualTo(arrivalCode);
        assertThat(hashes.get("departure_code_hmac")).isNotEqualTo(departureCode);
        Instant arrivalFrom = Instant.parse(readField(result, "arrivalFrom"));
        Instant arrivalUntil = Instant.parse(readField(result, "arrivalUntil"));
        Instant departureFrom = Instant.parse(readField(result, "departureFrom"));
        Instant departureUntil = Instant.parse(readField(result, "departureUntil"));

        assertThat(arrivalUntil).isAfter(arrivalFrom);
        assertThat(departureFrom).isEqualTo(arrivalFrom);
        assertThat(arrivalUntil).isAfter(departureFrom);
        assertThat(departureUntil).isEqualTo(checkOut.plus(Duration.ofHours(2)));
    }

    @Test
    void cancelledReservationLosesItsCode() throws Exception {
        Setup setup = confirmedStayAroundNow();
        MvcResult issued = issue(setup.token(), setup.reservationId()).andExpect(status().isCreated()).andReturn();
        String arrivalCode = readField(issued, "arrivalCode");
        String departureCode = readField(issued, "departureCode");

        mvc.perform(post("/api/reservations/" + setup.reservationId() + "/cancel")
                        .header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isOk());

        verify(setup.cabinId(), arrivalCode, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("DENIED"));
        verify(setup.cabinId(), departureCode, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("DENIED"));
        issue(setup.token(), setup.reservationId()).andExpect(status().isUnprocessableEntity());
    }

    @Test
    void wrongCodeIsDenied() throws Exception {
        Setup setup = confirmedStayAroundNow();
        String code = issueCode(setup.token(), setup.reservationId());

        verify(setup.cabinId(), differentCode(code), DEVICE_KEY).andExpect(jsonPath("$.outcome").value("DENIED"));
    }

    @Test
    void codeHashIsBoundToTheCanonicalDeviceAssignedToTheCabin() throws Exception {
        Setup setup = confirmedStayAroundNow();
        MvcResult issued = issue(setup.token(), setup.reservationId()).andExpect(status().isCreated()).andReturn();
        String arrivalCode = readField(issued, "arrivalCode");
        String departureCode = readField(issued, "departureCode");
        MvcResult secondBox = mvc.perform(post("/api/key-boxes").header("Authorization", "Bearer " + setup.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceId\":\"box-" + UUID.randomUUID() + "\",\"name\":\"replacement box\"}"))
                .andExpect(status().isCreated()).andReturn();

        jdbc.update("update slots set key_box_id = ? where cabin_id = ?",
                UUID.fromString(readField(secondBox, "id")), UUID.fromString(setup.cabinId()));

        verify(setup.cabinId(), arrivalCode, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("DENIED"));
        verify(setup.cabinId(), departureCode, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("DENIED"));
    }

    @Test
    void codesAreBoundToTheirOriginalCabin() throws Exception {
        Setup setup = confirmedStayAroundNow();
        MvcResult issued = issue(setup.token(), setup.reservationId()).andExpect(status().isCreated()).andReturn();
        String arrivalCode = readField(issued, "arrivalCode");
        String departureCode = readField(issued, "departureCode");
        UUID keyBoxId = jdbc.queryForObject("select key_box_id from slots where cabin_id = ?", UUID.class,
                UUID.fromString(setup.cabinId()));
        String secondCabinId = createCabin(setup.token());
        mvc.perform(post("/api/key-boxes/" + keyBoxId + "/slots")
                        .header("Authorization", "Bearer " + setup.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"slotNumber\":2,\"cabinId\":\"" + secondCabinId + "\"}"))
                .andExpect(status().isCreated());

        verify(secondCabinId, arrivalCode, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("DENIED"));
        verify(secondCabinId, departureCode, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("DENIED"));
    }

    @Test
    void repeatedFailuresLockTheCabinEvenForTheRightCode() throws Exception {
        Setup setup = confirmedStayAroundNow();
        String code = issueCode(setup.token(), setup.reservationId());
        String wrong = differentCode(code);

        for (int i = 0; i < 5; i++) {
            verify(setup.cabinId(), wrong, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("DENIED"));
        }
        verify(setup.cabinId(), code, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("LOCKED_OUT"));
    }

    @Test
    void codeIsNotValidBeforeCheckIn() throws Exception {
        Setup setup = confirmedStay(Instant.now().plus(2, ChronoUnit.DAYS), Instant.now().plus(4, ChronoUnit.DAYS));
        String code = issueCode(setup.token(), setup.reservationId());

        verify(setup.cabinId(), code, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("DENIED"));
    }

    @Test
    void pendingReservationGetsNoCodeUntilConfirmed() throws Exception {
        String token = registerAndGetToken();
        String cabinId = createCabin(token);
        String boxDeviceId = "box-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult box = mvc.perform(post("/api/key-boxes").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceId\":\"" + boxDeviceId + "\",\"name\":\"test box\"}"))
                .andExpect(status().isCreated()).andReturn();
        mvc.perform(post("/api/key-boxes/" + readField(box, "id") + "/slots")
                        .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"slotNumber\":1,\"cabinId\":\"" + cabinId + "\"}"))
                .andExpect(status().isCreated());
        MvcResult request = mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(publicReservationBody(cabinId, Instant.now().minus(1, ChronoUnit.HOURS),
                                Instant.now().plus(1, ChronoUnit.DAYS))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING")).andReturn();
        String reservationId = readField(request, "id");

        issue(token, reservationId).andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/api/reservations/" + reservationId + "/confirm").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"));
        issue(token, reservationId).andExpect(status().isCreated());
    }

    @Test
    void issuingAgainReplacesThePreviousCode() throws Exception {
        Setup setup = confirmedStayAroundNow();
        MvcResult firstResult = issue(setup.token(), setup.reservationId()).andExpect(status().isCreated()).andReturn();
        String first = readField(firstResult, "arrivalCode");
        String firstDeparture = readField(firstResult, "departureCode");
        String second = issueCode(setup.token(), setup.reservationId());

        if (!first.equals(second)) {
            verify(setup.cabinId(), first, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("DENIED"));
        }
        verify(setup.cabinId(), firstDeparture, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("DENIED"));
        verify(setup.cabinId(), second, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("GRANTED"));
    }

    @Test
    void overdueCannotReissueAfterDepartureWindowExpires() throws Exception {
        Setup setup = confirmedStay(Instant.now().minus(1, ChronoUnit.DAYS), Instant.now().plus(1, ChronoUnit.DAYS));
        String oldDeparture = issueDepartureCode(setup.token(), setup.reservationId());
        jdbc.update("update reservations set check_out_at = ?, status = 'OVERDUE' where id = ?",
                java.sql.Timestamp.from(Instant.now().minus(3, ChronoUnit.HOURS)), UUID.fromString(setup.reservationId()));

        issue(setup.token(), setup.reservationId()).andExpect(status().isUnprocessableEntity());
        assertThat(jdbc.queryForObject("select count(*) from access_codes where reservation_id = ? and revoked_at is null",
                Integer.class, UUID.fromString(setup.reservationId()))).isEqualTo(1);
        assertThat(oldDeparture).matches("\\d{6}");
    }

    @Test
    void checkedOutReservationCannotUseAnIssuedCode() throws Exception {
        Setup setup = confirmedStayAroundNow();
        MvcResult issued = issue(setup.token(), setup.reservationId()).andExpect(status().isCreated()).andReturn();
        String arrivalCode = readField(issued, "arrivalCode");
        String departureCode = readField(issued, "departureCode");
        assertThat(reservations.markCheckedIn(UUID.fromString(setup.cabinId()), Instant.now())).isTrue();
        assertThat(reservations.markCheckedOut(UUID.fromString(setup.cabinId()))).isTrue();

        verify(setup.cabinId(), arrivalCode, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("DENIED"));
        verify(setup.cabinId(), departureCode, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("DENIED"));
        issue(setup.token(), setup.reservationId()).andExpect(status().isUnprocessableEntity());
    }

    @Test
    void otherOwnerCannotIssueACode() throws Exception {
        Setup setup = confirmedStayAroundNow();

        issue(registerAndGetToken(), setup.reservationId()).andExpect(status().isNotFound());
    }

    @Test
    void stateIsNotIssuedUntilCodesExist() throws Exception {
        Setup setup = confirmedStayAroundNow();

        state(setup.token(), setup.reservationId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.issued").value(false)).andExpect(jsonPath("$.validPair").value(false))
                .andExpect(jsonPath("$.arrival").value("NONE")).andExpect(jsonPath("$.departure").value("NONE"))
                .andExpect(jsonPath("$.arrivalFrom").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void stateShowsAnActivePairAfterIssueAndReissueWithoutExposingCodes() throws Exception {
        Setup setup = confirmedStayAroundNow();
        MvcResult first = issue(setup.token(), setup.reservationId()).andExpect(status().isCreated()).andReturn();
        MvcResult second = issue(setup.token(), setup.reservationId()).andExpect(status().isCreated()).andReturn();

        MvcResult state = state(setup.token(), setup.reservationId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.issued").value(true)).andExpect(jsonPath("$.validPair").value(true))
                .andExpect(jsonPath("$.arrival").value("ACTIVE")).andExpect(jsonPath("$.departure").value("ACTIVE"))
                .andExpect(jsonPath("$.arrivalUntil").isString()).andExpect(jsonPath("$.departureUntil").isString())
                .andReturn();
        String body = state.getResponse().getContentAsString();
        assertThat(body).doesNotContain("arrivalCode", "departureCode", "Hmac");
        for (MvcResult issued : List.of(first, second)) {
            assertThat(body).doesNotContain(readField(issued, "arrivalCode"), readField(issued, "departureCode"));
        }
        assertThat(jdbc.queryForObject("select count(*) from access_codes where reservation_id = ? and revoked_at is null",
                Integer.class, UUID.fromString(setup.reservationId()))).isEqualTo(1);
    }

    @Test
    void stateAfterCheckInHasOnlyTheDepartureCode() throws Exception {
        Setup setup = confirmedStay(Instant.now().minus(1, ChronoUnit.DAYS), Instant.now().plus(30, ChronoUnit.MINUTES));
        assertThat(reservations.markCheckedIn(UUID.fromString(setup.cabinId()), Instant.now())).isTrue();
        issue(setup.token(), setup.reservationId()).andExpect(status().isCreated());

        state(setup.token(), setup.reservationId()).andExpect(jsonPath("$.arrival").value("NONE"))
                .andExpect(jsonPath("$.departure").value("ACTIVE")).andExpect(jsonPath("$.validPair").value(true));
    }

    @Test
    void stateShowsUsedAndExpiredPhases() throws Exception {
        Setup setup = confirmedStayAroundNow();
        String code = issueCode(setup.token(), setup.reservationId());
        verify(setup.cabinId(), code, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("GRANTED"));

        //the opening does not use the arrival pin up, the check-in does
        state(setup.token(), setup.reservationId()).andExpect(jsonPath("$.arrival").value("ACTIVE"))
                .andExpect(jsonPath("$.validPair").value(true));
        assertThat(reservations.markCheckedIn(UUID.fromString(setup.cabinId()), Instant.now())).isTrue();
        state(setup.token(), setup.reservationId()).andExpect(jsonPath("$.arrival").value("USED"))
                .andExpect(jsonPath("$.validPair").value(true));

        Setup expired = confirmedStayAroundNow();
        issue(expired.token(), expired.reservationId()).andExpect(status().isCreated());
        jdbc.update("update access_codes set departure_until = ? where reservation_id = ?",
                java.sql.Timestamp.from(Instant.now().minusSeconds(60)), UUID.fromString(expired.reservationId()));
        state(expired.token(), expired.reservationId()).andExpect(jsonPath("$.departure").value("EXPIRED"))
                .andExpect(jsonPath("$.validPair").value(false));
    }

    @Test
    void stateIsNotIssuedAfterCancellationRevokesTheCodes() throws Exception {
        Setup setup = confirmedStayAroundNow();
        issue(setup.token(), setup.reservationId()).andExpect(status().isCreated());
        mvc.perform(post("/api/reservations/" + setup.reservationId() + "/cancel")
                        .header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isOk());

        state(setup.token(), setup.reservationId()).andExpect(jsonPath("$.issued").value(false))
                .andExpect(jsonPath("$.validPair").value(false));
    }

    @Test
    void otherOwnerCannotReadTheState() throws Exception {
        Setup setup = confirmedStayAroundNow();

        state(registerAndGetToken(), setup.reservationId()).andExpect(status().isNotFound());
    }

    @Test
    void stateRequiresLogin() throws Exception {
        mvc.perform(get("/api/reservations/" + UUID.randomUUID() + "/access-code"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void issuingRequiresLogin() throws Exception {
        mvc.perform(post("/api/reservations/" + UUID.randomUUID() + "/access-code"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void deviceEndpointRejectsMissingOrWrongKey() throws Exception {
        String body = verifyBody(UUID.randomUUID().toString(), "123456");

        mvc.perform(post("/api/device/access/verify").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/device/access/verify").header("X-Device-Key", "wrong")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void malformedCodeIsRejected() throws Exception {
        verify(UUID.randomUUID().toString(), "12ab56", DEVICE_KEY).andExpect(status().isBadRequest());
    }

    @Test
    void everyConcurrentScanWithTheArrivalPinOpensAndTheCheckInUsesItUpOnce() throws Exception {
        Setup setup = confirmedStayAroundNow();
        String code = issueCode(setup.token(), setup.reservationId());
        UUID cabinId = UUID.fromString(setup.cabinId());

        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<AccessDecision>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            Callable<AccessDecision> scan = () -> {
                ready.countDown();
                go.await();
                return verification.verify(cabinId, code);
            };
            results.add(pool.submit(scan));
        }
        ready.await();
        go.countDown();

        long granted = 0;
        for (Future<AccessDecision> result : results) {
            if (result.get(30, TimeUnit.SECONDS).outcome() == AccessOutcome.GRANTED) {
                granted++;
            }
        }
        pool.shutdown();

        assertThat(granted).isEqualTo(threads);
        assertThat(reservations.markCheckedIn(cabinId, Instant.now())).isTrue();
        assertThat(reservations.markCheckedIn(cabinId, Instant.now())).isFalse();
        assertThat(verification.verify(cabinId, code).outcome()).isEqualTo(AccessOutcome.DENIED);
    }

    @Test
    void onlyOneOfManyConcurrentDepartureScansWinsAfterCheckIn() throws Exception {
        Setup setup = confirmedStayAroundNow();
        String code = issueDepartureCode(setup.token(), setup.reservationId());
        UUID cabinId = UUID.fromString(setup.cabinId());
        assertThat(reservations.markCheckedIn(cabinId, Instant.now())).isTrue();

        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<AccessDecision>> results = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return verification.verify(cabinId, code);
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            long granted = 0;
            for (Future<AccessDecision> result : results) {
                if (result.get(30, TimeUnit.SECONDS).outcome() == AccessOutcome.GRANTED) {
                    granted++;
                }
            }
            assertThat(granted).isEqualTo(1);
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void scanAndKeyRemovalAreSerializedForTheSameCabinWithoutDeadlock() throws Exception {
        Setup setup = confirmedStayAroundNow();
        String arrivalCode = issueCode(setup.token(), setup.reservationId());
        String deviceId = jdbc.queryForObject("select device_id from key_boxes k join slots s on s.key_box_id = k.id "
                + "where s.cabin_id = ?", String.class, UUID.fromString(setup.cabinId()));
        UUID cabinId = UUID.fromString(setup.cabinId());
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Future<AccessDecision> scan = pool.submit(() -> {
            ready.countDown();
            go.await();
            return verification.verify(cabinId, arrivalCode);
        });
        Future<?> keyRemoved = pool.submit(() -> {
            ready.countDown();
            go.await();
            deviceEvents.handle(deviceId, new EventMessage(UUID.randomUUID(), EventType.KEY_REMOVED, 1,
                    Instant.now(), null));
            return null;
        });
        ready.await();
        go.countDown();

        scan.get(30, TimeUnit.SECONDS);
        keyRemoved.get(30, TimeUnit.SECONDS);
        pool.shutdown();

        //a key removal alone, without an opening and a door close, does not check the stay in
        assertThat(reservations.get(UUID.fromString(setup.reservationId())).getStatus())
                .isEqualTo(com.smartkey.reservation.domain.ReservationStatus.CONFIRMED);
        assertThat(verification.verify(cabinId, arrivalCode).outcome()).isEqualTo(AccessOutcome.GRANTED);
    }

    @Test
    void cancellationAndScanFinishWithoutDeadlockAndCancellationRevokesCode() throws Exception {
        Setup setup = confirmedStayAroundNow();
        String code = issueCode(setup.token(), setup.reservationId());
        UUID cabinId = UUID.fromString(setup.cabinId());
        UUID reservationId = UUID.fromString(setup.reservationId());
        UUID ownerId = jdbc.queryForObject("select p.owner_id from cabins c join properties p on p.id = c.property_id where c.id = ?",
                UUID.class, cabinId);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> cancellation = pool.submit(() -> {
                ready.countDown();
                start.await();
                reservations.cancelForOwner(reservationId, ownerId);
                return null;
            });
            Future<AccessDecision> scan = pool.submit(() -> {
                ready.countDown();
                start.await();
                return verification.verify(cabinId, code);
            });
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            cancellation.get(30, TimeUnit.SECONDS);
            assertThat(scan.get(30, TimeUnit.SECONDS).outcome())
                    .isIn(AccessOutcome.GRANTED, AccessOutcome.DENIED);
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }

        assertThat(reservations.get(reservationId).getStatus())
                .isEqualTo(com.smartkey.reservation.domain.ReservationStatus.CANCELLED);
        assertThat(jdbc.queryForObject("select count(*) from access_codes where reservation_id = ? and revoked_at is null",
                Integer.class, reservationId)).isZero();
        assertThat(verification.verify(cabinId, code).outcome()).isEqualTo(AccessOutcome.DENIED);
    }

    @Test
    void cancellationAndIssuanceFinishWithCancelledReservationAndNoActiveCodes() throws Exception {
        Setup setup = confirmedStayAroundNow();
        UUID cabinId = UUID.fromString(setup.cabinId());
        UUID reservationId = UUID.fromString(setup.reservationId());
        UUID ownerId = jdbc.queryForObject("select p.owner_id from cabins c join properties p on p.id = c.property_id where c.id = ?",
                UUID.class, cabinId);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> cancellation = pool.submit(() -> {
                ready.countDown();
                start.await();
                reservations.cancelForOwner(reservationId, ownerId);
                return null;
            });
            Future<Boolean> issuance = pool.submit(() -> {
                ready.countDown();
                start.await();
                try {
                    accessCodes.issue(reservationId, ownerId);
                    return true;
                } catch (BusinessRuleException expectedWhenCancellationWins) {
                    return false;
                }
            });
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            cancellation.get(30, TimeUnit.SECONDS);
            assertThat(issuance.get(30, TimeUnit.SECONDS)).isIn(true, false);
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }

        assertThat(reservations.get(reservationId).getStatus())
                .isEqualTo(com.smartkey.reservation.domain.ReservationStatus.CANCELLED);
        assertThat(jdbc.queryForObject("select count(*) from access_codes where reservation_id = ? and revoked_at is null",
                Integer.class, reservationId)).isZero();
    }

    private record Setup(String token, String cabinId, String reservationId) {
    }

    private Setup confirmedStayAroundNow() throws Exception {
        return confirmedStay(Instant.now().minus(1, ChronoUnit.HOURS), Instant.now().plus(1, ChronoUnit.DAYS));
    }

    private Setup confirmedStay(Instant checkIn, Instant checkOut) throws Exception {
        String token = registerAndGetToken();
        String cabinId = createCabin(token);
        String deviceId = "box-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult box = mvc.perform(post("/api/key-boxes").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceId\":\"" + deviceId + "\",\"name\":\"test box\"}"))
                .andExpect(status().isCreated()).andReturn();
        String boxId = readField(box, "id");
        mvc.perform(post("/api/key-boxes/" + boxId + "/slots").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"slotNumber\":1,\"cabinId\":\"" + cabinId + "\"}"))
                .andExpect(status().isCreated());
        MvcResult created = mvc.perform(post("/api/reservations/manual").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(reservationBody(cabinId, checkIn, checkOut)))
                .andExpect(status().isCreated()).andReturn();
        return new Setup(token, cabinId, readField(created, "id"));
    }

    private String reservationBody(String cabinId, Instant checkIn, Instant checkOut) {
        return """
                {"cabinId":"%s","guestName":"ion popescu","guestEmail":"ion@example.com","guestCount":2,
                 "checkIn":"%s","checkOut":"%s"}
                """.formatted(cabinId, checkIn.truncatedTo(ChronoUnit.SECONDS), checkOut.truncatedTo(ChronoUnit.SECONDS));
    }

    private ResultActions issue(String token, String reservationId) throws Exception {
        return mvc.perform(post("/api/reservations/" + reservationId + "/access-code")
                .header("Authorization", "Bearer " + token));
    }

    private ResultActions state(String token, String reservationId) throws Exception {
        return mvc.perform(get("/api/reservations/" + reservationId + "/access-code")
                .header("Authorization", "Bearer " + token));
    }

    private String issueCode(String token, String reservationId) throws Exception {
        MvcResult result = issue(token, reservationId).andExpect(status().isCreated())
                .andExpect(jsonPath("$.arrivalCode").isString()).andReturn();
        String code = readField(result, "arrivalCode");
        assertThat(code).matches("\\d{6}");
        return code;
    }

    private String issueDepartureCode(String token, String reservationId) throws Exception {
        MvcResult result = issue(token, reservationId).andExpect(status().isCreated()).andReturn();
        return readField(result, "departureCode");
    }

    private ResultActions verify(String cabinId, String code, String deviceKey) throws Exception {
        return mvc.perform(post("/api/device/access/verify").header("X-Device-Key", deviceKey)
                .contentType(MediaType.APPLICATION_JSON).content(verifyBody(cabinId, code)));
    }

    private String verifyBody(String cabinId, String code) {
        return "{\"cabinId\":\"" + cabinId + "\",\"code\":\"" + code + "\"}";
    }

    private String differentCode(String code) {
        return code.equals("000000") ? "000001" : "000000";
    }

    private String registerAndGetToken() throws Exception {
        return createVerifiedOwnerToken();
    }

    private String createCabin(String token) throws Exception {
        MvcResult current = mvc.perform(get("/api/properties/me/public-profile")
                        .header("Authorization", "Bearer " + token)).andExpect(status().isOk()).andReturn();
        String slug = readField(current, "slug");
        String profile = """
                {"slug":"%s","name":"Test property","description":"Public test stay","location":"Brasov",
                 "publicEmail":"host@example.test","publicPhone":"","publicVisible":true,
                 "checkInTime":"15:00:00","checkOutTime":"11:00:00","timezone":"Europe/Bucharest",
                 "currency":"EUR","termsVersion":"terms-1","termsText":"Terms",
                 "cancellationPolicyVersion":"cancel-1","cancellationPolicy":"Cancellation policy",
                 "guestCancellationEnabled":true,"cancellationDeadlineHours":24,"paymentMethods":[
                   {"method":"CASH","enabled":true,"instructions":"Pay at property"},
                   {"method":"BANK_TRANSFER","enabled":false,"instructions":""},
                   {"method":"REVOLUT","enabled":false,"instructions":""}]}
                """.formatted(slug);
        mvc.perform(put("/api/properties/me/public-profile").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(profile)).andExpect(status().isOk());
        MvcResult result = mvc.perform(post("/api/cabins").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"cabana lac\",\"description\":\"langa lac\",\"capacity\":4,"
                                + "\"houseRules\":\"\",\"facilities\":[\"Wi-Fi\"],\"featured\":true}"))
                .andExpect(status().isCreated()).andReturn();
        return readField(result, "id");
    }

    private String publicReservationBody(String cabinId, Instant checkIn, Instant checkOut) throws Exception {
        String slug = jdbc.queryForObject("select p.slug from properties p join cabins c on c.property_id = p.id "
                + "where c.id = ?", String.class, UUID.fromString(cabinId));
        var zone = java.time.ZoneId.of("Europe/Bucharest");
        Instant localCheckIn = checkIn.atZone(zone).toLocalDate().atTime(15, 0).atZone(zone).toInstant();
        Instant localCheckOut = checkOut.atZone(zone).toLocalDate().atTime(11, 0).atZone(zone).toInstant();
        return """
                {"propertySlug":"%s","cabinId":"%s","guestName":"guest example",
                 "guestEmail":"guest-%s@example.test","guestCount":2,"checkIn":"%s","checkOut":"%s",
                 "paymentMethod":"CASH","termsVersion":"terms-1","cancellationPolicyVersion":"cancel-1",
                 "termsAccepted":true,"cancellationPolicyAccepted":true,"privacyAccepted":true}
                """.formatted(slug, cabinId, UUID.randomUUID(), localCheckIn, localCheckOut);
    }

    private String readField(MvcResult result, String field) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).get(field).asText();
    }
}
