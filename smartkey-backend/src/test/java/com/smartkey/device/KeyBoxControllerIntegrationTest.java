package com.smartkey.device;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.MvcResult;

class KeyBoxControllerIntegrationTest extends DeviceTestSupport {

    @Test
    void withoutProvisioningTheBoxRegistersWithAPendingAccount() throws Exception {
        String token = registerAndGetToken();
        String deviceId = newDeviceId();
        MvcResult created = mvc.perform(post("/api/key-boxes").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"deviceId\":\"" + deviceId + "\",\"name\":\"box\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.mqttCredentials").doesNotExist()).andReturn();
        String boxId = readField(created, "id");

        mvc.perform(get("/api/key-boxes/" + boxId + "/mqtt-credentials").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.username").value(deviceId));
        mvc.perform(post("/api/key-boxes/" + boxId + "/mqtt-credentials").header("Authorization", "Bearer " + token))
                .andExpect(status().isServiceUnavailable());
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
                "select last_error from device_mqtt_credentials where device_id = ?", String.class, deviceId))
                .isEqualTo("PROVISIONING_DISABLED");
    }

    @Test
    void ownerRegistersABoxAndAssignsACabinToASlot() throws Exception {
        String token = registerAndGetToken();
        String cabinId = createCabin(token);
        String deviceId = newDeviceId();

        String boxId = registerBox(token, deviceId);
        assignSlot(token, boxId, 1, cabinId);

        mvc.perform(get("/api/key-boxes").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].deviceId").value(deviceId))
                .andExpect(jsonPath("$[0].online").value(false))
                .andExpect(jsonPath("$[0].slots", hasSize(1)))
                .andExpect(jsonPath("$[0].slots[0].cabinId").value(cabinId))
                .andExpect(jsonPath("$[0].slots[0].keyState").value("UNKNOWN"));
    }

    @Test
    void sameDeviceIdCannotBeRegisteredTwice() throws Exception {
        String token = registerAndGetToken();
        String deviceId = newDeviceId();
        registerBox(token, deviceId);

        postBox(token, deviceId).andExpect(status().isConflict());
    }

    @Test
    void deviceIdWithUnsafeCharactersIsRefused() throws Exception {
        String token = registerAndGetToken();

        postBox(token, "bad id/+").andExpect(status().isBadRequest());
    }

    @Test
    void slotAndCabinAreUsedOnlyOnce() throws Exception {
        String token = registerAndGetToken();
        String cabinId = createCabin(token);
        String otherCabinId = createCabin(token);
        String boxId = registerBox(token, newDeviceId());
        assignSlot(token, boxId, 1, cabinId);

        postSlot(token, boxId, 1, otherCabinId).andExpect(status().isConflict());
        postSlot(token, boxId, 2, cabinId).andExpect(status().isConflict());
    }

    @Test
    void invalidSlotNumberIsRefused() throws Exception {
        String token = registerAndGetToken();
        String cabinId = createCabin(token);
        String boxId = registerBox(token, newDeviceId());

        postSlot(token, boxId, 0, cabinId).andExpect(status().isBadRequest());
    }

    @Test
    void concurrentAssignmentsCannotUseTheSameSlot() throws Exception {
        String token = registerAndGetToken();
        String firstCabinId = createCabin(token);
        String secondCabinId = createCabin(token);
        String boxId = registerBox(token, newDeviceId());
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Integer> first = executor.submit(() -> assignAfterStart(token, boxId, firstCabinId, ready, start));
            Future<Integer> second = executor.submit(() -> assignAfterStart(token, boxId, secondCabinId, ready, start));
            ready.await();
            start.countDown();

            int firstStatus = first.get();
            int secondStatus = second.get();
            org.assertj.core.api.Assertions.assertThat(java.util.Set.of(firstStatus, secondStatus))
                    .containsExactlyInAnyOrder(201, 409);
        }
    }

    @Test
    void anotherOwnerSeesNothingAndCannotTouchTheBox() throws Exception {
        String owner = registerAndGetToken();
        String cabinId = createCabin(owner);
        String boxId = registerBox(owner, newDeviceId());
        String stranger = registerAndGetToken();
        String strangerCabin = createCabin(stranger);

        mvc.perform(get("/api/key-boxes").header("Authorization", "Bearer " + stranger))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        postSlot(stranger, boxId, 1, strangerCabin).andExpect(status().isNotFound());
        postSlot(owner, boxId, 1, strangerCabin).andExpect(status().isNotFound());
        mvc.perform(get("/api/key-boxes/" + boxId + "/events").header("Authorization", "Bearer " + stranger))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/key-boxes/" + boxId + "/commands").header("Authorization", "Bearer " + stranger))
                .andExpect(status().isNotFound());
        postSlot(owner, boxId, 1, cabinId).andExpect(status().isCreated());
    }

    @Test
    void endpointsNeedALogin() throws Exception {
        mvc.perform(get("/api/key-boxes")).andExpect(status().isUnauthorized());
    }

    @Test
    void eventHistoryUsesKeysetCursorAndAlertsHaveTheirOwnEndpoint() throws Exception {
        Setup setup = setupAroundNow();
        sendEvent(setup, com.smartkey.device.domain.EventType.TAMPER, 1, Instant.now().minus(2, ChronoUnit.SECONDS));
        sendEvent(setup, com.smartkey.device.domain.EventType.TAMPER, 1, Instant.now().minus(1, ChronoUnit.SECONDS));

        MvcResult firstPage = mvc.perform(get("/api/key-boxes/" + setup.keyBoxId() + "/events")
                        .header("Authorization", "Bearer " + setup.token()).param("limit", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1))).andReturn();
        JsonNode event = objectMapper.readTree(firstPage.getResponse().getContentAsString()).get(0);
        mvc.perform(get("/api/key-boxes/" + setup.keyBoxId() + "/events")
                        .header("Authorization", "Bearer " + setup.token()).param("limit", "1")
                        .param("beforeAt", event.get("occurredAt").asText())
                        .param("beforeId", event.get("eventId").asText()))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].eventId").value(org.hamcrest.Matchers.not(event.get("eventId").asText())));

        mvc.perform(get("/api/key-boxes/" + setup.keyBoxId() + "/alerts")
                        .header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].type").value("TAMPER"));
    }

    @Test
    void alertCursorWalksEveryAlertOnceEvenWhenTimestampsAreEqual() throws Exception {
        Setup setup = setupAroundNow();
        Instant same = Instant.now().minus(10, ChronoUnit.SECONDS);
        for (int i = 0; i < 3; i++) {
            sendEvent(setup, com.smartkey.device.domain.EventType.TAMPER, 1, same);
        }
        sendEvent(setup, com.smartkey.device.domain.EventType.TAMPER, 1, same.minusSeconds(5));

        java.util.Set<String> seen = new java.util.HashSet<>();
        String beforeAt = null;
        String beforeId = null;
        for (int page = 0; page < 10; page++) {
            var request = get("/api/key-boxes/" + setup.keyBoxId() + "/alerts")
                    .header("Authorization", "Bearer " + setup.token()).param("limit", "1");
            if (beforeAt != null) {
                request = request.param("beforeAt", beforeAt).param("beforeId", beforeId);
            }
            JsonNode rows = objectMapper.readTree(mvc.perform(request).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString());
            if (rows.isEmpty()) {
                break;
            }
            JsonNode row = rows.get(0);
            org.junit.jupiter.api.Assertions.assertTrue(seen.add(row.get("eventId").asText()), "alert returned twice");
            beforeAt = row.get("occurredAt").asText();
            beforeId = row.get("eventId").asText();
        }
        org.junit.jupiter.api.Assertions.assertEquals(4, seen.size());
    }

    private ResultActions postBox(String token, String deviceId) throws Exception {
        return mvc.perform(post("/api/key-boxes").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"deviceId\":\"" + deviceId + "\",\"name\":\"main box\"}"));
    }

    private ResultActions postSlot(String token, String boxId, int slot, String cabinId) throws Exception {
        return mvc.perform(post("/api/key-boxes/" + boxId + "/slots").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"slotNumber\":" + slot + ",\"cabinId\":\"" + cabinId + "\"}"));
    }

    private int assignAfterStart(String token, String boxId, String cabinId, CountDownLatch ready,
                                 CountDownLatch start) throws Exception {
        ready.countDown();
        start.await();
        return postSlot(token, boxId, 1, cabinId).andReturn().getResponse().getStatus();
    }
}
