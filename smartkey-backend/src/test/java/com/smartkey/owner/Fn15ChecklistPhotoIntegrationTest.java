package com.smartkey.owner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

import com.smartkey.cabin.service.LocalCabinPhotoStorage;
import com.fasterxml.jackson.databind.JsonNode;

class Fn15ChecklistPhotoIntegrationTest extends Fn15Support {

    @Autowired
    private LocalCabinPhotoStorage storage;

    @Autowired
    private CleaningChecklistService checklist;

    //checklist

    @Test
    void templateIsSnapshottedIntoNewTasksAndLaterEditsDoNotChangeThem() throws Exception {
        Setup setup = setupAroundNow();
        saveTemplate(setup, "[\"Aspirat\",\"Schimbat lenjeria\"]", false).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0]").value("Aspirat")).andExpect(jsonPath("$.required").value(false));
        UUID taskId = checkedOutTask(setup);
        saveTemplate(setup, "[\"Altceva\"]", false).andExpect(status().isOk());

        mvc.perform(get("/api/cleaning/tasks/" + taskId + "/checklist").header("Authorization", bearer(setup.token())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].label").value("Aspirat")).andExpect(jsonPath("$[0].done").value(false));
        operationsService.onCheckedOut(new com.smartkey.reservation.service.ReservationCheckedOutEvent(
                UUID.fromString(setup.reservationId()), java.time.Instant.now()));
        assertThat(jdbc.queryForObject("select count(*) from cleaning_task_items where task_id=?", Integer.class, taskId))
                .isEqualTo(2);
        assertThat(auditCount(ownerIdOf(setup), "CHECKLIST_TEMPLATE_UPDATED")).isEqualTo(2);
    }

    @Test
    void templateRulesAndIsolation() throws Exception {
        Setup setup = setupAroundNow();
        String intruder = createVerifiedOwnerToken();

        mvc.perform(get("/api/cabins/" + setup.cabinId() + "/checklist").header("Authorization", bearer(intruder)))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/cabins/" + setup.cabinId() + "/checklist").header("Authorization", bearer(intruder))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"items\":[\"x\"],\"required\":true}"))
                .andExpect(status().isNotFound());
        saveTemplate(setup, "[\" \"]", false).andExpect(status().isBadRequest());
        saveTemplate(setup, "[\"" + "a".repeat(161) + "\"]", false).andExpect(status().isBadRequest());
        saveTemplate(setup, "[" + "\"x\",".repeat(50) + "\"x\"]", false).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select count(*) from cabin_checklist_items where cabin_id=?", Integer.class,
                UUID.fromString(setup.cabinId()))).isZero();
    }

    @Test
    void requiredChecklistBlocksCleanForOwnerStaffAndCleanerLinkUntilComplete() throws Exception {
        Setup setup = setupAroundNow();
        saveTemplate(setup, "[\"Aspirat\",\"Gunoi\"]", true).andExpect(status().isOk())
                .andExpect(jsonPath("$.required").value(true));
        UUID taskId = checkedOutTask(setup);
        String staff = acceptStaff(setup, "CLEANING");
        String link = shareToken(setup, taskId);

        setStatusAsOwner(setup, taskId, "CLEAN").andExpect(status().isConflict());
        setStatusAsStaff(staff, taskId, "CLEAN").andExpect(status().isConflict());
        mvc.perform(post("/api/public/cleaning-tasks/" + link).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"CLEAN\"}")).andExpect(status().isConflict());
        setStatusAsOwner(setup, taskId, "IN_PROGRESS").andExpect(status().isOk());
        assertThat(notifications("CABIN_CLEAN", taskId)).isZero();

        JsonNode items = objectMapper.readTree(mvc.perform(get("/api/staff/cleaning/tasks/" + taskId + "/checklist")
                .header("Authorization", bearer(staff))).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString());
        tick(staff, taskId, items.get(0).get("id").asText(), true);
        setStatusAsStaff(staff, taskId, "CLEAN").andExpect(status().isConflict());
        tick(staff, taskId, items.get(1).get("id").asText(), true);
        setStatusAsStaff(staff, taskId, "CLEAN").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLEAN"));
        assertThat(notifications("CABIN_CLEAN", taskId)).isEqualTo(1);

        tick(staff, taskId, items.get(0).get("id").asText(), false);
        assertThat(jdbc.queryForObject("select count(*) from cleaning_task_items where task_id=? and done_at is null",
                Integer.class, taskId)).isEqualTo(1);
    }

    @Test
    void checklistIsOptionalByDefaultAndNeverBlocksATaskWithoutItems() throws Exception {
        Setup withTemplate = setupAroundNow();
        saveTemplate(withTemplate, "[\"Aspirat\"]", false).andExpect(status().isOk());
        UUID optional = checkedOutTask(withTemplate);
        setStatusAsOwner(withTemplate, optional, "CLEAN").andExpect(status().isOk());

        Setup noItems = setupAroundNow();
        UUID oldTask = checkedOutTask(noItems);
        saveTemplate(noItems, "[\"Aspirat\"]", true).andExpect(status().isOk());
        setStatusAsOwner(noItems, oldTask, "CLEAN").andExpect(status().isOk());
    }

    @Test
    void checklistAndPhotosAreIsolatedByOwnerAndGrant() throws Exception {
        Setup setup = setupAroundNow();
        Setup other = setupAroundNow();
        UUID taskId = checkedOutTask(setup);
        UUID otherTask = checkedOutTask(other);
        String outsider = acceptStaff(other, "CLEANING");
        String reader = acceptStaff(setup, "RESERVATIONS");
        String intruder = createVerifiedOwnerToken();
        UUID itemId = insertItem(taskId);

        for (String token : List.of(outsider, reader)) {
            mvc.perform(get("/api/staff/cleaning/tasks/" + taskId + "/checklist").header("Authorization", bearer(token)))
                    .andExpect(status().isNotFound());
            mvc.perform(patch("/api/staff/cleaning/tasks/" + taskId + "/checklist/" + itemId)
                            .header("Authorization", bearer(token)).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"done\":true}")).andExpect(status().isNotFound());
            upload(true, token, taskId, "image/png", image("png")).andExpect(status().isNotFound());
        }
        mvc.perform(get("/api/cleaning/tasks/" + taskId + "/checklist").header("Authorization", bearer(intruder)))
                .andExpect(status().isNotFound());
        upload(false, intruder, taskId, "image/png", image("png")).andExpect(status().isNotFound());
        mvc.perform(get("/api/cleaning/tasks/" + otherTask + "/photos").header("Authorization", bearer(setup.token())))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/cleaning/tasks/" + taskId + "/checklist").header("Authorization", bearer(outsider)))
                .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("select count(*) from cleaning_task_photos where task_id in (?,?)",
                Integer.class, taskId, otherTask)).isZero();
    }

    //photos

    @Test
    void staffUploadsAnImageAndOnlyAuthorizedUsersCanReadIt() throws Exception {
        Setup setup = setupAroundNow();
        UUID taskId = checkedOutTask(setup);
        String staff = acceptStaff(setup, "CLEANING");
        String intruder = createVerifiedOwnerToken();
        byte[] png = image("png");

        var created = upload(true, staff, taskId, "image/png", png, "../../evil.png").andExpect(status().isCreated())
                .andExpect(jsonPath("$.contentType").value("image/png"))
                .andExpect(jsonPath("$.storageKey").doesNotExist()).andReturn();
        JsonNode photo = objectMapper.readTree(created.getResponse().getContentAsString());
        String key = jdbc.queryForObject("select storage_key from cleaning_task_photos where id=?", String.class,
                UUID.fromString(photo.get("id").asText()));
        assertThat(key).matches("[0-9a-f-]{36}\\.png");
        assertThat(created.getResponse().getContentAsString()).doesNotContain(key);
        assertThat(storage.read(key)).containsExactly(png);
        assertThat(auditCount(ownerIdOf(setup), "CLEANING_PHOTO_ADDED")).isEqualTo(1);

        mvc.perform(get(photo.get("url").asText()).header("Authorization", bearer(staff)))
                .andExpect(status().isOk()).andExpect(content().bytes(png))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
        mvc.perform(get("/api/cleaning/tasks/" + taskId + "/photos/" + photo.get("id").asText())
                        .header("Authorization", bearer(setup.token())))
                .andExpect(status().isOk()).andExpect(content().bytes(png));
        mvc.perform(get("/api/cleaning/tasks/" + taskId + "/photos").header("Authorization", bearer(setup.token())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/cleaning/tasks/" + taskId + "/photos/" + photo.get("id").asText())
                        .header("Authorization", bearer(intruder))).andExpect(status().isNotFound());
        mvc.perform(get("/api/cleaning/tasks/" + taskId + "/photos/" + UUID.randomUUID())
                .header("Authorization", bearer(setup.token()))).andExpect(status().isNotFound());
        mvc.perform(get("/api/cleaning/tasks/" + taskId + "/photos/" + photo.get("id").asText()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void invalidFilesAreRejectedAndNothingIsStored() throws Exception {
        Setup setup = setupAroundNow();
        UUID taskId = checkedOutTask(setup);
        upload(false, setup.token(), taskId, "text/plain", "not an image".getBytes()).andExpect(status().isUnprocessableEntity());
        upload(false, setup.token(), taskId, "image/png", "<script>alert(1)</script>".getBytes())
                .andExpect(status().isUnprocessableEntity());
        upload(false, setup.token(), taskId, "image/png", new byte[0]).andExpect(status().isUnprocessableEntity());
        upload(false, setup.token(), taskId, "image/png", new byte[LocalCabinPhotoStorage_MAX + 1])
                .andExpect(status().isUnprocessableEntity());
        assertThat(jdbc.queryForObject("select count(*) from cleaning_task_photos where task_id=?", Integer.class, taskId))
                .isZero();
    }

    @Test
    void photoCountIsCappedAndOwnerDeletionRemovesTheFile() throws Exception {
        Setup setup = setupAroundNow();
        UUID taskId = checkedOutTask(setup);
        String staff = acceptStaff(setup, "CLEANING");
        byte[] jpeg = image("jpeg");
        String firstId = null;
        for (int index = 0; index < CleaningChecklistService.MAX_PHOTOS_PER_TASK; index++) {
            var result = upload(false, setup.token(), taskId, "image/jpeg", jpeg).andExpect(status().isCreated()).andReturn();
            if (firstId == null) firstId = objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
        }
        upload(true, staff, taskId, "image/jpeg", jpeg).andExpect(status().isUnprocessableEntity());

        String key = jdbc.queryForObject("select storage_key from cleaning_task_photos where id=?", String.class,
                UUID.fromString(firstId));
        Path file = mediaRoot().resolve(key);
        assertThat(Files.exists(file)).isTrue();
        mvc.perform(delete("/api/staff/cleaning/tasks/" + taskId + "/photos/" + firstId)
                .header("Authorization", bearer(staff))).andExpect(status().is4xxClientError());
        assertThat(Files.exists(file)).isTrue();
        mvc.perform(delete("/api/cleaning/tasks/" + taskId + "/photos/" + firstId)
                .header("Authorization", bearer(setup.token()))).andExpect(status().isNoContent());
        assertThat(Files.exists(file)).isFalse();
        assertThat(auditCount(ownerIdOf(setup), "CLEANING_PHOTO_DELETED")).isEqualTo(1);
        mvc.perform(delete("/api/cleaning/tasks/" + taskId + "/photos/" + firstId)
                .header("Authorization", bearer(setup.token()))).andExpect(status().isNotFound());
    }

    @Test
    void aFailedTransactionRemovesTheStoredFile() throws Exception {
        Setup setup = setupAroundNow();
        UUID taskId = checkedOutTask(setup);
        UUID ownerId = ownerIdOf(setup);
        int before = fileCount();
        org.springframework.transaction.support.TransactionTemplate transaction =
                new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        try {
            transaction.executeWithoutResult(status -> {
                checklist.uploadPhoto(ownerId, false, taskId,
                        new MockMultipartFile("file", "a.png", "image/png", imageBytes("png")));
                throw new IllegalStateException("force rollback");
            });
        } catch (IllegalStateException expected) {
            assertThat(expected.getMessage()).isEqualTo("force rollback");
        }
        assertThat(fileCount()).isEqualTo(before);
        assertThat(jdbc.queryForObject("select count(*) from cleaning_task_photos where task_id=?", Integer.class, taskId))
                .isZero();
    }

    @Autowired
    private org.springframework.transaction.PlatformTransactionManager transactionManager;

    private static final int LocalCabinPhotoStorage_MAX = (int) LocalCabinPhotoStorage.MAX_FILE_SIZE;

    private byte[] imageBytes(String format) {
        try {
            return image(format);
        } catch (java.io.IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private int fileCount() throws Exception {
        try (var files = Files.list(mediaRoot())) {
            return (int) files.count();
        }
    }

    private ResultActions saveTemplate(Setup setup, String items, boolean required) throws Exception {
        return mvc.perform(put("/api/cabins/" + setup.cabinId() + "/checklist")
                .header("Authorization", bearer(setup.token())).contentType(MediaType.APPLICATION_JSON)
                .content("{\"items\":" + items + ",\"required\":" + required + "}"));
    }

    private ResultActions setStatusAsOwner(Setup setup, UUID taskId, String status) throws Exception {
        return mvc.perform(patch("/api/cleaning/tasks/" + taskId).header("Authorization", bearer(setup.token()))
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"" + status + "\"}"));
    }

    private ResultActions setStatusAsStaff(String staff, UUID taskId, String status) throws Exception {
        return mvc.perform(patch("/api/staff/cleaning/tasks/" + taskId).header("Authorization", bearer(staff))
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"" + status + "\"}"));
    }

    private void tick(String staff, UUID taskId, String itemId, boolean done) throws Exception {
        mvc.perform(patch("/api/staff/cleaning/tasks/" + taskId + "/checklist/" + itemId)
                        .header("Authorization", bearer(staff)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"done\":" + done + "}"))
                .andExpect(status().isOk());
    }

    private String shareToken(Setup setup, UUID taskId) throws Exception {
        var link = mvc.perform(post("/api/cleaning/tasks/" + taskId + "/share-link")
                .header("Authorization", bearer(setup.token()))).andExpect(status().isOk()).andReturn();
        return objectMapper.readTree(link.getResponse().getContentAsString()).get("token").asText();
    }

    private UUID insertItem(UUID taskId) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into cleaning_task_items(id,task_id,position,label) values (?,?,0,'x')", id, taskId);
        return id;
    }

    private ResultActions upload(boolean staff, String token, UUID taskId, String type, byte[] content) throws Exception {
        return upload(staff, token, taskId, type, content, "photo.png");
    }

    private ResultActions upload(boolean staff, String token, UUID taskId, String type, byte[] content, String name)
            throws Exception {
        String base = staff ? "/api/staff/cleaning/tasks/" : "/api/cleaning/tasks/";
        return mvc.perform(multipart(base + taskId + "/photos").file(new MockMultipartFile("file", name, type, content))
                .header("Authorization", bearer(token)));
    }
}
