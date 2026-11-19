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

class Fn15CleanNotificationIntegrationTest extends Fn15Support {

    @Test
    void ownerMarkingATaskCleanNotifiesTheOwnerOnceAndNeverTheOtherOwner() throws Exception {
        Setup setup = setupAroundNow();
        String otherOwner = createVerifiedOwnerToken();
        UUID taskId = checkedOutTask(setup);

        updateAsOwner(setup, taskId, "IN_PROGRESS");
        assertThat(notifications("CABIN_CLEAN", taskId)).isZero();

        updateAsOwner(setup, taskId, "CLEAN");
        assertThat(notifications("CABIN_CLEAN", taskId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select email_status from owner_notifications where category='CABIN_CLEAN' "
                + "and source_id=?", String.class, taskId)).isEqualTo("PENDING");

        updateAsOwner(setup, taskId, "TO_CLEAN");
        updateAsOwner(setup, taskId, "CLEAN");
        updateAsOwner(setup, taskId, "CLEAN");
        assertThat(notifications("CABIN_CLEAN", taskId)).isEqualTo(1);

        mvc.perform(get("/api/owner/notifications").header("Authorization", bearer(setup.token())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[?(@.category == 'CABIN_CLEAN')]").isNotEmpty());
        mvc.perform(get("/api/owner/notifications").header("Authorization", bearer(otherOwner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[?(@.category == 'CABIN_CLEAN')]").isEmpty());
    }

    @Test
    void staffMarkingATaskCleanNotifiesTheOwner() throws Exception {
        Setup setup = setupAroundNow();
        UUID taskId = checkedOutTask(setup);
        String staff = acceptStaff(setup, "CLEANING");

        mvc.perform(patch("/api/staff/cleaning/tasks/" + taskId).header("Authorization", bearer(staff))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isOk());
        assertThat(notifications("CABIN_CLEAN", taskId)).isZero();
        mvc.perform(patch("/api/staff/cleaning/tasks/" + taskId).header("Authorization", bearer(staff))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CLEAN\"}"))
                .andExpect(status().isOk());

        assertThat(notifications("CABIN_CLEAN", taskId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select owner_id from owner_notifications where category='CABIN_CLEAN' "
                + "and source_id=?", UUID.class, taskId)).isEqualTo(ownerIdOf(setup));
    }

    @Test
    void cleanerLinkMarkingATaskCleanNotifiesTheOwner() throws Exception {
        Setup setup = setupAroundNow();
        UUID taskId = checkedOutTask(setup);
        var link = mvc.perform(post("/api/cleaning/tasks/" + taskId + "/share-link")
                        .header("Authorization", bearer(setup.token())))
                .andExpect(status().isOk()).andReturn();
        String token = objectMapper.readTree(link.getResponse().getContentAsString()).get("token").asText();

        mvc.perform(post("/api/public/cleaning-tasks/" + token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CLEAN\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLEAN"));

        assertThat(notifications("CABIN_CLEAN", taskId)).isEqualTo(1);
    }

    @Test
    void notificationTextNeverContainsGuestOrAccessData() throws Exception {
        Setup setup = setupAroundNow();
        UUID taskId = checkedOutTask(setup);
        updateAsOwner(setup, taskId, "CLEAN");

        String body = jdbc.queryForObject("select body from owner_notifications where category='CABIN_CLEAN' "
                + "and source_id=?", String.class, taskId);
        assertThat(body).doesNotContainIgnoringCase("pin").doesNotContain("@");
    }

    private void updateAsOwner(Setup setup, UUID taskId, String status) throws Exception {
        mvc.perform(patch("/api/cleaning/tasks/" + taskId).header("Authorization", bearer(setup.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"" + status + "\"}"))
                .andExpect(status().isOk());
    }
}
