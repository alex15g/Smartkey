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
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.smartkey.device.DeviceTestSupport;
import com.smartkey.reservation.service.ReservationCheckedOutEvent;

//negative and isolation scenarios for maintenance, cleaning and the owner audit log
class OwnerOperationsIsolationIntegrationTest extends DeviceTestSupport {

    @Autowired
    private OwnerOperationsService operations;

    @Test
    void maintenanceTicketRejectsInvalidInputAndForeignCabins() throws Exception {
        Setup setup = setupAroundNow();
        String intruder = createVerifiedOwnerToken();

        createTicket(setup.token(), setup.cabinId(), " ", "40").andExpect(status().isBadRequest());
        createTicket(setup.token(), setup.cabinId(), "Boiler", "-1").andExpect(status().isBadRequest());
        createTicket(setup.token(), setup.cabinId(), "x".repeat(161), "40").andExpect(status().isBadRequest());
        createTicket(intruder, setup.cabinId(), "Boiler", "40").andExpect(status().isNotFound());
        mvc.perform(post("/api/maintenance/tickets").contentType(MediaType.APPLICATION_JSON)
                        .content(ticketBody(setup.cabinId(), "Boiler", "40")))
                .andExpect(status().isUnauthorized());

        assertThat(ticketCount(setup.cabinId())).isZero();
    }

    @Test
    void maintenanceTicketCannotBeReadOrChangedByAnotherOwner() throws Exception {
        Setup setup = setupAroundNow();
        String ticketId = id(createTicket(setup.token(), setup.cabinId(), "Leaking tap", "15").andExpect(status().isOk()));
        String intruder = createVerifiedOwnerToken();

        updateTicket(intruder, ticketId, "RESOLVED").andExpect(status().isNotFound());
        mvc.perform(get("/api/maintenance/tickets/" + ticketId + "/history").header("Authorization", "Bearer " + intruder))
                .andExpect(status().isNotFound());
        updateTicket(setup.token(), ticketId, "CLOSED_FOREVER").andExpect(status().isUnprocessableEntity());

        assertThat(jdbc.queryForObject("select status from maintenance_tickets where id = ?", String.class,
                UUID.fromString(ticketId))).isEqualTo("OPEN");
        assertThat(jdbc.queryForObject("select count(*) from maintenance_ticket_events where ticket_id = ?",
                Integer.class, UUID.fromString(ticketId))).isEqualTo(1);
        mvc.perform(get("/api/maintenance/tickets").header("Authorization", "Bearer " + setup.token())
                        .param("status", "OPEN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(ticketId));
        mvc.perform(get("/api/maintenance/tickets").header("Authorization", "Bearer " + setup.token())
                        .param("status", "RESOLVED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void cleaningTaskIsOwnerScopedAndTheGuestLinkIsLimited() throws Exception {
        Setup setup = setupAroundNow();
        String taskId = cleaningTask(setup);
        String intruder = createVerifiedOwnerToken();

        mvc.perform(patch("/api/cleaning/tasks/" + taskId).header("Authorization", "Bearer " + intruder)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CLEAN\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/cleaning/tasks/" + taskId + "/share-link").header("Authorization", "Bearer " + intruder))
                .andExpect(status().isNotFound());
        mvc.perform(patch("/api/cleaning/tasks/" + taskId).header("Authorization", "Bearer " + setup.token())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"DIRTY\"}"))
                .andExpect(status().isUnprocessableEntity());

        String firstLink = shareLink(setup, taskId);
        //the cleaner link cannot move a task back to the owner only state
        mvc.perform(post("/api/public/cleaning-tasks/" + firstLink).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"TO_CLEAN\"}"))
                .andExpect(status().isUnprocessableEntity());
        String secondLink = shareLink(setup, taskId);
        mvc.perform(get("/api/public/cleaning-tasks/" + firstLink)).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/cleaning-tasks/" + secondLink)).andExpect(status().isOk())
                .andExpect(jsonPath("$.guestName").doesNotExist());
        mvc.perform(get("/api/public/cleaning-tasks/" + "0".repeat(64))).andExpect(status().isNotFound());

        assertThat(jdbc.queryForObject("select status from cleaning_tasks where id = ?", String.class,
                UUID.fromString(taskId))).isEqualTo("TO_CLEAN");
        assertThat(jdbc.queryForObject("select count(*) from cleaning_task_access_tokens where token_hash in (?, ?)",
                Integer.class, firstLink, secondLink)).isZero();
    }

    @Test
    void auditLogIsOwnerScopedAndHoldsNoSecrets() throws Exception {
        Setup setup = setupAroundNow();
        String pin = issueCode(setup);
        createTicket(setup.token(), setup.cabinId(), "Window", "10").andExpect(status().isOk());
        String taskId = cleaningTask(setup);
        String link = shareLink(setup, taskId);
        String invitePath = objectMapper.readTree(mvc.perform(post("/api/owner/team/invitations")
                        .header("Authorization", "Bearer " + setup.token()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"audit-" + UUID.randomUUID() + "@example.test\",\"cabinId\":\""
                                + setup.cabinId() + "\",\"permission\":\"CLEANING\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("path").asText();
        String inviteToken = invitePath.substring(invitePath.lastIndexOf('/') + 1);

        JsonNode audit = audit(setup.token());
        String serialized = audit.toString();
        assertThat(serialized).contains("ACCESS_CODES_REISSUED", "MAINTENANCE_TICKET_CREATED",
                "CLEANING_LINK_CREATED", "STAFF_INVITE_CREATED", "RESERVATION_CREATED");
        assertThat(serialized).doesNotContain(pin, link, inviteToken);
        String stored = String.join("|", jdbc.queryForList("select coalesce(detail, '') from owner_audit_log l "
                + "join users u on u.id = l.owner_id join properties p on p.owner_id = u.id join cabins c on c.property_id = p.id "
                + "where c.id = ?", String.class, UUID.fromString(setup.cabinId())));
        assertThat(stored).doesNotContain(pin, link, inviteToken);

        assertThat(audit(createVerifiedOwnerToken())).isEmpty();
        mvc.perform(get("/api/owner/audit").param("from", "2020-01-01T00:00:00Z").param("to", "2030-01-01T00:00:00Z"))
                .andExpect(status().isUnauthorized());
    }

    private ResultActions createTicket(String token, String cabinId, String title, String cost) throws Exception {
        return mvc.perform(post("/api/maintenance/tickets").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(ticketBody(cabinId, title, cost)));
    }

    private String ticketBody(String cabinId, String title, String cost) throws Exception {
        return objectMapper.writeValueAsString(java.util.Map.of("cabinId", cabinId, "title", title,
                "category", "Plumbing", "cost", new java.math.BigDecimal(cost), "currency", "EUR",
                "openedAt", LocalDate.now().toString()));
    }

    private ResultActions updateTicket(String token, String ticketId, String status) throws Exception {
        return mvc.perform(patch("/api/maintenance/tickets/" + ticketId).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"" + status + "\",\"cost\":20}"));
    }

    private int ticketCount(String cabinId) {
        return jdbc.queryForObject("select count(*) from maintenance_tickets where cabin_id = ?", Integer.class,
                UUID.fromString(cabinId));
    }

    private String cleaningTask(Setup setup) {
        operations.onCheckedOut(new ReservationCheckedOutEvent(UUID.fromString(setup.reservationId()), java.time.Instant.now()));
        return jdbc.queryForObject("select id from cleaning_tasks where reservation_id = ?", UUID.class,
                UUID.fromString(setup.reservationId())).toString();
    }

    private String shareLink(Setup setup, String taskId) throws Exception {
        return readField(mvc.perform(post("/api/cleaning/tasks/" + taskId + "/share-link")
                .header("Authorization", "Bearer " + setup.token())).andExpect(status().isOk()).andReturn(), "token");
    }

    private JsonNode audit(String token) throws Exception {
        String body = mvc.perform(get("/api/owner/audit").header("Authorization", "Bearer " + token)
                        .param("from", Instant.now().minusSeconds(3600).toString())
                        .param("to", Instant.now().plusSeconds(3600).toString()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }

    private String id(ResultActions result) throws Exception {
        return readField(result.andReturn(), "id");
    }
}
