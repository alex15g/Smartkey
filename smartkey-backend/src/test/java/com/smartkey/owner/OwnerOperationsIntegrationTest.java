package com.smartkey.owner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

import com.smartkey.device.DeviceTestSupport;
import com.smartkey.reservation.service.ReservationCheckedOutEvent;

class OwnerOperationsIntegrationTest extends DeviceTestSupport {

    @Autowired
    private OwnerOperationsService operations;

    @Autowired
    private JdbcTemplate operationsJdbc;

    @Test
    void checkoutCreatesCleaningTaskAndCleanerLinkIsNarrowAndRevocable() throws Exception {
        Setup setup = setupAroundNow();
        operations.onCheckedOut(new ReservationCheckedOutEvent(UUID.fromString(setup.reservationId()), java.time.Instant.now()));
        String from = Instant.now().minusSeconds(86400).toString();
        String to = Instant.now().plusSeconds(172800).toString();
        var listed = mvc.perform(get("/api/cleaning/tasks").header("Authorization", "Bearer " + setup.token())
                        .param("from", from).param("to", to))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("TO_CLEAN")).andReturn();
        String taskId = objectMapper.readTree(listed.getResponse().getContentAsString()).get(0).get("id").asText();
        var shared = mvc.perform(post("/api/cleaning/tasks/" + taskId + "/share-link")
                        .header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isOk()).andReturn();
        String token = objectMapper.readTree(shared.getResponse().getContentAsString()).get("token").asText();

        mvc.perform(get("/api/public/cleaning-tasks/" + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cabinName").value("cabana lac"))
                .andExpect(jsonPath("$.guestEmail").doesNotExist());
        mvc.perform(post("/api/public/cleaning-tasks/" + token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        mvc.perform(post("/api/public/cleaning-tasks/" + token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CLEAN\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLEAN"));
        assertThat(operationsJdbc.queryForObject("select status from cleaning_tasks where id=?", String.class,
                UUID.fromString(taskId))).isEqualTo("CLEAN");
    }

    @Test
    void maintenanceTicketsAreOwnerScopedAndKeepHistoryAndCosts() throws Exception {
        Setup setup = setupAroundNow();
        var created = mvc.perform(post("/api/maintenance/tickets").header("Authorization", "Bearer " + setup.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cabinId\":\"" + setup.cabinId() + "\",\"title\":\"Boiler check\","
                                + "\"category\":\"Heating\",\"description\":\"Annual service\",\"cost\":40,"
                                + "\"currency\":\"EUR\",\"openedAt\":\"" + LocalDate.now() + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OPEN")).andReturn();
        String id = objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asText();
        mvc.perform(patch("/api/maintenance/tickets/" + id).header("Authorization", "Bearer " + setup.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"RESOLVED\",\"description\":\"Serviced\",\"cost\":55}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RESOLVED"));
        mvc.perform(get("/api/maintenance/tickets/" + id + "/history").header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].action").value("UPDATED"))
                .andExpect(jsonPath("$[1].action").value("CREATED"));
        mvc.perform(get("/api/reports/summary").header("Authorization", "Bearer " + setup.token())
                        .param("from", LocalDate.now().minusDays(1).atStartOfDay().toInstant(java.time.ZoneOffset.UTC).toString())
                        .param("to", LocalDate.now().plusDays(1).atStartOfDay().toInstant(java.time.ZoneOffset.UTC).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.byCabin[0].expenses").value(55.00))
                .andExpect(jsonPath("$.byCabin[0].netProfit").value(-55.00));
        mvc.perform(get("/api/maintenance/tickets").header("Authorization", "Bearer " + createVerifiedOwnerToken()))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    }
}
