package com.smartkey.owner;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import com.smartkey.device.DeviceTestSupport;
import com.smartkey.reservation.service.ReservationCheckedOutEvent;

class StaffTeamIntegrationTest extends DeviceTestSupport {

    @Test
    void reservationGrantCreatesStaffAccountAndLimitsTheRoleToAssignedCabins() throws Exception {
        Setup setup = setupAroundNow();
        String otherCabin = createCabin(setup.token());
        createReservation(setup.token(), otherCabin, Instant.now().plusSeconds(7200), Instant.now().plusSeconds(86400));
        String staffToken = acceptInvitation(setup, "RESERVATIONS");
        String from = Instant.now().minusSeconds(86400).toString();
        String to = Instant.now().plusSeconds(172800).toString();
        var staffBookings = mvc.perform(get("/api/staff/reservations").header("Authorization", "Bearer " + staffToken)
                        .param("from", from).param("to", to))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].cabinId").value(setup.cabinId()))
                .andExpect(jsonPath("$[0].guestEmail").doesNotExist()).andReturn();
        org.assertj.core.api.Assertions.assertThat(objectMapper.readTree(staffBookings.getResponse().getContentAsString()).size()).isEqualTo(1);
        mvc.perform(get("/api/staff/cleaning/tasks").header("Authorization", "Bearer " + staffToken)
                        .param("from", from).param("to", to))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get("/api/cabins").header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/cabins/" + setup.cabinId() + "/pricing").header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/reservations/" + setup.reservationId() + "/payments")
                        .header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/expenses?from=" + from + "&to=" + to).header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/reports/summary?from=" + from + "&to=" + to).header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/owner/audit?from=" + from + "&to=" + to).header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/staff/reservations").header("Authorization", "Bearer " + setup.token())
                        .param("from", from).param("to", to))
                .andExpect(status().isForbidden());
    }

    @Test
    void cleaningGrantAllowsOnlyAssignedTaskAndOwnerCanRevokeIt() throws Exception {
        Setup setup = setupAroundNow();
        operationsService.onCheckedOut(new ReservationCheckedOutEvent(UUID.fromString(setup.reservationId())));
        String staffToken = acceptInvitation(setup, "CLEANING");
        String from = Instant.now().minusSeconds(86400).toString();
        String to = Instant.now().plusSeconds(172800).toString();
        var listed = mvc.perform(get("/api/staff/cleaning/tasks").header("Authorization", "Bearer " + staffToken)
                        .param("from", from).param("to", to))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("TO_CLEAN")).andReturn();
        String taskId = objectMapper.readTree(listed.getResponse().getContentAsString()).get(0).get("id").asText();
        mvc.perform(patch("/api/staff/cleaning/tasks/" + taskId).header("Authorization", "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CLEAN\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLEAN"));

        var team = mvc.perform(get("/api/owner/team").header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isOk()).andReturn();
        String grantId = objectMapper.readTree(team.getResponse().getContentAsString()).get("grants").get(0).get("id").asText();
        mvc.perform(delete("/api/owner/team/grants/" + grantId).header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/staff/cleaning/tasks").header("Authorization", "Bearer " + staffToken)
                        .param("from", from).param("to", to))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        operationsService.onCheckedOut(new ReservationCheckedOutEvent(UUID.fromString(setup.reservationId())));
        UUID assignedTaskId = jdbc.queryForObject("select id from cleaning_tasks where reservation_id=?", UUID.class,
                UUID.fromString(setup.reservationId()));
        mvc.perform(patch("/api/staff/cleaning/tasks/" + assignedTaskId).header("Authorization", "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CLEAN\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(patch("/api/staff/cleaning/tasks/" + taskId).header("Authorization", "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void pendingInvitationCanBeRevokedAndExpiredOrAcceptedTokensCannotBeReused() throws Exception {
        Setup setup = setupAroundNow();
        var revokedInvite = createInvitation(setup, "revoke@example.test", "CLEANING");
        String revokedToken = tokenFromPath(revokedInvite.get("path").asText());
        mvc.perform(delete("/api/owner/team/invitations/" + revokedInvite.get("id").asText())
                        .header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/public/staff-invitations/" + revokedToken)).andExpect(status().isNotFound());
        mvc.perform(post("/api/public/staff-invitations/" + revokedToken + "/accept")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"A-strong-test-password\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/owner/team/invitations/" + revokedInvite.get("id").asText())
                        .header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isNotFound());

        var expiredInvite = createInvitation(setup, "expired@example.test", "RESERVATIONS");
        UUID expiredId = UUID.fromString(expiredInvite.get("id").asText());
        String expiredToken = tokenFromPath(expiredInvite.get("path").asText());
        jdbc.update("update owner_staff_invites set expires_at=now()-interval '1 second' where id=?", expiredId);
        mvc.perform(get("/api/public/staff-invitations/" + expiredToken)).andExpect(status().isNotFound());
        mvc.perform(post("/api/public/staff-invitations/" + expiredToken + "/accept")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"A-strong-test-password\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/owner/team").header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.invitations").isEmpty());
    }

    private String acceptInvitation(Setup setup, String permission) throws Exception {
        String email = "staff-" + UUID.randomUUID() + "@example.test";
        var invitation = mvc.perform(post("/api/owner/team/invitations").header("Authorization", "Bearer " + setup.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"cabinId\":\"" + setup.cabinId()
                                + "\",\"permission\":\"" + permission + "\"}"))
                .andExpect(status().isOk()).andReturn();
        String path = objectMapper.readTree(invitation.getResponse().getContentAsString()).get("path").asText();
        String token = tokenFromPath(path);
        mvc.perform(get("/api/public/staff-invitations/" + token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));
        mvc.perform(post("/api/public/staff-invitations/" + token + "/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"A-strong-test-password\"}"))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/public/staff-invitations/" + token + "/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"A-strong-test-password\"}"))
                .andExpect(status().isNotFound());
        var login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"A-strong-test-password\"}"))
                .andExpect(status().isOk()).andReturn();
        return objectMapper.readTree(login.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private com.fasterxml.jackson.databind.JsonNode createInvitation(Setup setup, String email, String permission) throws Exception {
        var result = mvc.perform(post("/api/owner/team/invitations").header("Authorization", "Bearer " + setup.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"cabinId\":\"" + setup.cabinId()
                                + "\",\"permission\":\"" + permission + "\"}"))
                .andExpect(status().isOk()).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private String tokenFromPath(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    @org.springframework.beans.factory.annotation.Autowired
    private OwnerOperationsService operationsService;
}
