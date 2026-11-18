package com.smartkey.owner;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.smartkey.device.DeviceTestSupport;

class OwnerDashboardIntegrationTest extends DeviceTestSupport {

    @Test
    void dashboardShowsRecentAlertsAndMarksTheAffectedCabin() throws Exception {
        Setup setup = setupAroundNow();
        jdbc.update("insert into device_events(key_box_id,slot_number,type,occurred_at,received_at) values (?,?,?,?,?)",
                UUID.fromString(setup.keyBoxId()), 1, "TAMPER", Timestamp.from(Instant.now()), Timestamp.from(Instant.now()));
        Instant from = Instant.now().minusSeconds(86400);
        Instant to = Instant.now().plusSeconds(86400);

        mvc.perform(get("/api/owner/dashboard").header("Authorization", "Bearer " + setup.token())
                        .param("from", from.toString()).param("to", to.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.alerts_24h").value(1))
                .andExpect(jsonPath("$.alerts[0].type").value("TAMPER"))
                .andExpect(jsonPath("$.alerts[0].cabinId").value(setup.cabinId()))
                .andExpect(jsonPath("$.cabinStates[0].status").value("ALERT"));
    }
}
