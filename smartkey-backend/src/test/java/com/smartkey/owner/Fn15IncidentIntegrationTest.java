package com.smartkey.owner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class Fn15IncidentIntegrationTest extends Fn15Support {

    @Test
    void ownerReportsAndWalksTheIncidentThroughItsLifecycle() throws Exception {
        Setup setup = setupAroundNow();
        UUID taskId = checkedOutTask(setup);
        String incident = createAsOwner(setup, taskId, "Geam spart");

        mvc.perform(get("/api/incidents").header("Authorization", bearer(setup.token())))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(incident))
                .andExpect(jsonPath("$[0].status").value("OPEN")).andExpect(jsonPath("$[0].reporterRole").value("OWNER"))
                .andExpect(jsonPath("$[0].cleaningTaskId").value(taskId.toString()));
        assertThat(auditCount(ownerIdOf(setup), "INCIDENT_CREATED")).isEqualTo(1);
        assertThat(notifications("INCIDENT_REPORTED", UUID.fromString(incident))).isZero();

        update(setup, incident, "IN_PROGRESS", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS")).andExpect(jsonPath("$.resolvedAt").doesNotExist());
        update(setup, incident, "RESOLVED", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.resolvedAt").exists());
        update(setup, incident, "OPEN", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.resolvedAt").doesNotExist());
        update(setup, incident, "CLOSED", null).andExpect(status().isUnprocessableEntity());

        mvc.perform(get("/api/incidents?status=OPEN").header("Authorization", bearer(setup.token())))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(incident));
        mvc.perform(get("/api/incidents?status=RESOLVED").header("Authorization", bearer(setup.token())))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get("/api/incidents/" + incident + "/history").header("Authorization", bearer(setup.token())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(4));
        assertThat(auditCount(ownerIdOf(setup), "INCIDENT_UPDATED")).isEqualTo(3);
    }

    @Test
    void staffWithACleaningGrantReportsAndTheOwnerIsNotifiedOnce() throws Exception {
        Setup setup = setupAroundNow();
        UUID taskId = checkedOutTask(setup);
        String staff = acceptStaff(setup, "CLEANING");

        var created = mvc.perform(post("/api/staff/incidents").header("Authorization", bearer(staff))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cabinId\":\"" + setup.cabinId() + "\",\"cleaningTaskId\":\"" + taskId
                                + "\",\"title\":\"Pata pe covor\",\"description\":\"langa semineu\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.contactId").doesNotExist()).andReturn();
        UUID incident = UUID.fromString(objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asText());

        assertThat(notifications("INCIDENT_REPORTED", incident)).isEqualTo(1);
        assertThat(auditCount(ownerIdOf(setup), "INCIDENT_CREATED")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select reporter_role from incidents where id=?", String.class, incident))
                .isEqualTo("STAFF");
        mvc.perform(get("/api/staff/incidents").header("Authorization", bearer(staff)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].contactId").doesNotExist());
        mvc.perform(get("/api/incidents").header("Authorization", bearer(setup.token())))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].reporterRole").value("STAFF"));
    }

    @Test
    void staffOutsideTheGrantOrWithAnotherPermissionCannotReport() throws Exception {
        Setup setup = setupAroundNow();
        Setup other = setupAroundNow();
        UUID otherTask = checkedOutTask(other);
        String cleaner = acceptStaff(setup, "CLEANING");
        String reader = acceptStaff(setup, "RESERVATIONS");

        report(cleaner, other.cabinId(), null).andExpect(status().isNotFound());
        report(reader, setup.cabinId(), null).andExpect(status().isNotFound());
        report(cleaner, setup.cabinId(), otherTask).andExpect(status().isNotFound());
        report(cleaner, setup.cabinId(), null).andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("select count(*) from incidents where cabin_id=?", Integer.class,
                UUID.fromString(other.cabinId()))).isZero();
    }

    @Test
    void anotherOwnerCannotSeeOrChangeAnIncident() throws Exception {
        Setup setup = setupAroundNow();
        String intruder = createVerifiedOwnerToken();
        String incident = createAsOwner(setup, null, "Priza arsa");

        mvc.perform(get("/api/incidents").header("Authorization", bearer(intruder)))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(patch("/api/incidents/" + incident).header("Authorization", bearer(intruder))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"RESOLVED\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/incidents/" + incident + "/history").header("Authorization", bearer(intruder)))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/incidents").header("Authorization", bearer(intruder))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cabinId\":\"" + setup.cabinId() + "\",\"title\":\"Intruder\"}"))
                .andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select status from incidents where id=?", String.class, UUID.fromString(incident)))
                .isEqualTo("OPEN");
    }

    @Test
    void ownerAssignsAnActiveOwnContactOnly() throws Exception {
        Setup setup = setupAroundNow();
        String intruder = createVerifiedOwnerToken();
        String incident = createAsOwner(setup, null, "Robinet");
        String contact = createContact(setup.token(), "Ion Instalator");
        String foreign = createContact(intruder, "Alt Meserias");

        update(setup, incident, "IN_PROGRESS", contact).andExpect(status().isOk())
                .andExpect(jsonPath("$.contactId").value(contact)).andExpect(jsonPath("$.contactName").value("Ion Instalator"));
        update(setup, incident, "IN_PROGRESS", foreign).andExpect(status().isNotFound());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/trade-contacts/" + contact).header("Authorization", bearer(setup.token())))
                .andExpect(status().isNoContent());
        String inactive = contact;
        update(setup, incident, "IN_PROGRESS", inactive).andExpect(status().isUnprocessableEntity());
        update(setup, incident, "IN_PROGRESS", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.contactId").doesNotExist());
    }

    @Test
    void rolesAndValidationAreEnforced() throws Exception {
        Setup setup = setupAroundNow();
        String staff = acceptStaff(setup, "CLEANING");

        mvc.perform(get("/api/incidents").header("Authorization", bearer(staff))).andExpect(status().isForbidden());
        mvc.perform(get("/api/trade-contacts").header("Authorization", bearer(staff))).andExpect(status().isForbidden());
        mvc.perform(get("/api/staff/incidents").header("Authorization", bearer(setup.token())))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/incidents").header("Authorization", bearer(setup.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cabinId\":\"" + setup.cabinId() + "\",\"title\":\"  \"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/staff/incidents").header("Authorization", bearer(staff))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"no cabin\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/incidents?status=BOGUS").header("Authorization", bearer(setup.token())))
                .andExpect(status().isUnprocessableEntity());
    }

    private String createAsOwner(Setup setup, UUID taskId, String title) throws Exception {
        String task = taskId == null ? "" : ",\"cleaningTaskId\":\"" + taskId + "\"";
        var result = mvc.perform(post("/api/incidents").header("Authorization", bearer(setup.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cabinId\":\"" + setup.cabinId() + "\"" + task + ",\"title\":\"" + title + "\"}"))
                .andExpect(status().isCreated()).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private org.springframework.test.web.servlet.ResultActions update(Setup setup, String incident, String status,
                                                                      String contactId) throws Exception {
        String contact = contactId == null ? "null" : "\"" + contactId + "\"";
        return mvc.perform(patch("/api/incidents/" + incident).header("Authorization", bearer(setup.token()))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"" + status + "\",\"contactId\":" + contact + "}"));
    }

    private org.springframework.test.web.servlet.ResultActions report(String staff, String cabinId, UUID taskId)
            throws Exception {
        String task = taskId == null ? "" : ",\"cleaningTaskId\":\"" + taskId + "\"";
        return mvc.perform(post("/api/staff/incidents").header("Authorization", bearer(staff))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"cabinId\":\"" + cabinId + "\"" + task + ",\"title\":\"Problema\"}"));
    }

    private String createContact(String token, String name) throws Exception {
        var result = mvc.perform(post("/api/trade-contacts").header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"trade\":\"Instalator\"}"))
                .andExpect(status().isCreated()).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }
}
