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

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class KeyBoxControllerIntegrationTest extends DeviceTestSupport {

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
