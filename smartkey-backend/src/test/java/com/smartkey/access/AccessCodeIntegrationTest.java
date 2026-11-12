package com.smartkey.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartkey.access.domain.AccessDecision;
import com.smartkey.access.domain.AccessOutcome;
import com.smartkey.access.service.AccessVerificationService;
import com.smartkey.support.PostgresTestBase;

@AutoConfigureMockMvc
class AccessCodeIntegrationTest extends PostgresTestBase {

    private static final String DEVICE_KEY = "test-device-key";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AccessVerificationService verification;

    @Test
    void ownerIssuesCodeAndDeviceOpensOnlyOnce() throws Exception {
        Setup setup = confirmedStayAroundNow();
        String code = issueCode(setup.token(), setup.reservationId());

        verify(setup.cabinId(), code, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("GRANTED"))
                .andExpect(jsonPath("$.phase").value("ARRIVAL"));
        verify(setup.cabinId(), code, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("DENIED"));
    }

    @Test
    void scanInsideTheDepartureWindowIsADepartureAndWorksOnce() throws Exception {
        //check-out in 30 minutes: the departure window opened 90 minutes ago
        Setup setup = confirmedStay(Instant.now().minus(1, ChronoUnit.DAYS), Instant.now().plus(30, ChronoUnit.MINUTES));
        String code = issueCode(setup.token(), setup.reservationId());

        verify(setup.cabinId(), code, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("GRANTED"))
                .andExpect(jsonPath("$.phase").value("DEPARTURE"));
        verify(setup.cabinId(), code, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("DENIED"));
    }

    @Test
    void issuedCodeHasSeparateNonOverlappingWindows() throws Exception {
        Setup setup = confirmedStayAroundNow();

        MvcResult result = issue(setup.token(), setup.reservationId()).andExpect(status().isCreated()).andReturn();
        Instant arrivalFrom = Instant.parse(readField(result, "arrivalFrom"));
        Instant arrivalUntil = Instant.parse(readField(result, "arrivalUntil"));
        Instant departureFrom = Instant.parse(readField(result, "departureFrom"));
        Instant departureUntil = Instant.parse(readField(result, "departureUntil"));

        assertThat(arrivalUntil).isAfter(arrivalFrom);
        assertThat(departureFrom).isEqualTo(arrivalUntil);
        assertThat(Duration.between(departureFrom, departureUntil)).isEqualTo(Duration.ofHours(4));
    }

    @Test
    void cancelledReservationLosesItsCode() throws Exception {
        Setup setup = confirmedStayAroundNow();
        String code = issueCode(setup.token(), setup.reservationId());

        mvc.perform(post("/api/reservations/" + setup.reservationId() + "/cancel")
                        .header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isOk());

        verify(setup.cabinId(), code, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("DENIED"));
        issue(setup.token(), setup.reservationId()).andExpect(status().isUnprocessableEntity());
    }

    @Test
    void wrongCodeIsDenied() throws Exception {
        Setup setup = confirmedStayAroundNow();
        String code = issueCode(setup.token(), setup.reservationId());

        verify(setup.cabinId(), differentCode(code), DEVICE_KEY).andExpect(jsonPath("$.outcome").value("DENIED"));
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
        MvcResult request = mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(reservationBody(cabinId, Instant.now().minus(1, ChronoUnit.HOURS),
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
        String first = issueCode(setup.token(), setup.reservationId());
        String second = issueCode(setup.token(), setup.reservationId());

        if (!first.equals(second)) {
            verify(setup.cabinId(), first, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("DENIED"));
        }
        verify(setup.cabinId(), second, DEVICE_KEY).andExpect(jsonPath("$.outcome").value("GRANTED"));
    }

    @Test
    void otherOwnerCannotIssueACode() throws Exception {
        Setup setup = confirmedStayAroundNow();

        issue(registerAndGetToken(), setup.reservationId()).andExpect(status().isNotFound());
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
    void onlyOneOfManyConcurrentScansWinsTheSameCode() throws Exception {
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

        assertThat(granted).isEqualTo(1);
    }

    private record Setup(String token, String cabinId, String reservationId) {
    }

    private Setup confirmedStayAroundNow() throws Exception {
        return confirmedStay(Instant.now().minus(1, ChronoUnit.HOURS), Instant.now().plus(1, ChronoUnit.DAYS));
    }

    private Setup confirmedStay(Instant checkIn, Instant checkOut) throws Exception {
        String token = registerAndGetToken();
        String cabinId = createCabin(token);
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

    private String issueCode(String token, String reservationId) throws Exception {
        MvcResult result = issue(token, reservationId).andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").isString()).andReturn();
        String code = readField(result, "code");
        assertThat(code).matches("\\d{6}");
        return code;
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
        String body = """
                {"email":"owner-%s@example.com","password":"a-very-strong-test-password","propertyName":"test property"}
                """.formatted(UUID.randomUUID());
        MvcResult result = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated()).andReturn();
        return readField(result, "accessToken");
    }

    private String createCabin(String token) throws Exception {
        MvcResult result = mvc.perform(post("/api/cabins").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"cabana lac\",\"description\":\"langa lac\",\"capacity\":4}"))
                .andExpect(status().isCreated()).andReturn();
        return readField(result, "id");
    }

    private String readField(MvcResult result, String field) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).get(field).asText();
    }
}
