package com.smartkey.owner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.smartkey.device.DeviceTestSupport;

//fn-14: calendar blocks, key boxes and slots, ical feeds and message templates are audited without secrets
class Fn14AuditCoverageIntegrationTest extends DeviceTestSupport {

    private static final String BODY_TEXT = "secret-body-text-4711";
    private static final String SUBJECT_TEXT = "secret-subject-text-4711";
    private static final String BLOCK_REASON = "private-reason-4711";

    private record Owner(String token, String cabinId, UUID ownerId) {
    }

    @Test
    void calendarBlockCreateAndDeleteAreAuditedWithoutTheReason() throws Exception {
        Owner owner = owner();
        String body = "{\"startAt\":\"2027-06-01T12:00:00Z\",\"endAt\":\"2027-06-03T08:00:00Z\",\"reason\":\""
                + BLOCK_REASON + "\"}";
        String blockId = readField(send(post("/api/calendar/blocks/cabins/" + owner.cabinId()), owner, body)
                .andExpect(status().isOk()).andReturn(), "id");

        Map<String, Object> created = onlyEntry(owner, "CALENDAR_BLOCK_CREATED");
        assertThat(created.get("entity_type")).isEqualTo("CALENDAR_BLOCK");
        assertThat(created.get("entity_id").toString()).isEqualTo(blockId);
        assertThat((String) created.get("detail")).contains("cabin=" + owner.cabinId());

        //an overlapping block is rejected and leaves no entry
        send(post("/api/calendar/blocks/cabins/" + owner.cabinId()), owner, body).andExpect(status().isConflict());
        assertThat(count(owner, "CALENDAR_BLOCK_CREATED")).isEqualTo(1);

        send(delete("/api/calendar/blocks/" + blockId + "/cabins/" + owner.cabinId()), owner, null)
                .andExpect(status().isOk());
        assertThat(onlyEntry(owner, "CALENDAR_BLOCK_DELETED").get("entity_id").toString()).isEqualTo(blockId);
        assertNoSecrets(owner, BLOCK_REASON);
    }

    @Test
    void anotherOwnerCannotDeleteABlockAndNothingIsAudited() throws Exception {
        Owner owner = owner();
        Owner other = owner();
        String blockId = readField(send(post("/api/calendar/blocks/cabins/" + owner.cabinId()), owner,
                "{\"startAt\":\"2027-07-01T12:00:00Z\",\"endAt\":\"2027-07-02T08:00:00Z\",\"reason\":\"maintenance\"}")
                .andExpect(status().isOk()).andReturn(), "id");

        send(delete("/api/calendar/blocks/" + blockId + "/cabins/" + owner.cabinId()), other, null)
                .andExpect(status().isNotFound());

        assertThat(count(owner, "CALENDAR_BLOCK_DELETED")).isZero();
        assertThat(count(other, "CALENDAR_BLOCK_DELETED")).isZero();
    }

    @Test
    void keyBoxRegistrationCredentialsAndSlotAssignmentAreAudited() throws Exception {
        Owner owner = owner();
        String deviceId = newDeviceId();
        String keyBoxId = registerBox(owner.token(), deviceId);
        assignSlot(owner.token(), keyBoxId, 2, owner.cabinId());

        Map<String, Object> registered = onlyEntry(owner, "KEY_BOX_REGISTERED");
        assertThat(registered.get("entity_id").toString()).isEqualTo(keyBoxId);
        Map<String, Object> slot = onlyEntry(owner, "KEY_BOX_SLOT_ASSIGNED");
        assertThat(slot.get("entity_type")).isEqualTo("KEY_BOX");
        assertThat((String) slot.get("detail")).isEqualTo("slot=2 cabin=" + owner.cabinId());
        assertNoSecrets(owner, deviceId);

        //a second box on the same slot or cabin is rejected and leaves no second entry
        assignSlotExpecting(owner, keyBoxId, 3, status().isConflict());
        assertThat(count(owner, "KEY_BOX_SLOT_ASSIGNED")).isEqualTo(1);

        //a duplicate device id is rejected and leaves no second entry
        send(post("/api/key-boxes"), owner, "{\"deviceId\":\"" + deviceId + "\",\"name\":\"again\"}")
                .andExpect(status().isConflict());
        assertThat(count(owner, "KEY_BOX_REGISTERED")).isEqualTo(1);
    }

    @Test
    void anotherOwnerCannotAssignASlotAndNothingIsAudited() throws Exception {
        Owner owner = owner();
        Owner other = owner();
        String keyBoxId = registerBox(owner.token(), newDeviceId());

        assignSlotExpecting(other, keyBoxId, 1, status().isNotFound());

        assertThat(count(owner, "KEY_BOX_SLOT_ASSIGNED")).isZero();
        assertThat(count(other, "KEY_BOX_SLOT_ASSIGNED")).isZero();
    }

    @Test
    void icalFeedChangesAreAuditedWithoutUrlsOrTokens() throws Exception {
        Owner owner = owner();
        String feedUrl = "https://calendar.example.test/export/" + UUID.randomUUID() + ".ics";
        String feedId = readField(send(post("/api/ical/import-feeds/cabins/" + owner.cabinId()), owner,
                "{\"url\":\"" + feedUrl + "\"}").andExpect(status().isOk()).andReturn(), "id");
        assertThat(onlyEntry(owner, "ICAL_IMPORT_FEED_ADDED").get("entity_id").toString()).isEqualTo(feedId);

        send(delete("/api/ical/import-feeds/" + feedId), owner, null).andExpect(status().isNoContent());
        assertThat(onlyEntry(owner, "ICAL_IMPORT_FEED_DELETED").get("entity_id").toString()).isEqualTo(feedId);

        String exportUrl = readField(send(post("/api/ical/export-feeds/cabins/" + owner.cabinId()), owner, null)
                .andExpect(status().isOk()).andReturn(), "url");
        String exportToken = exportUrl.substring(exportUrl.lastIndexOf('/') + 1).replace(".ics", "");
        Map<String, Object> rotated = onlyEntry(owner, "ICAL_EXPORT_TOKEN_ROTATED");
        assertThat(rotated.get("entity_type")).isEqualTo("ICAL_EXPORT_FEED");
        assertThat(rotated.get("entity_id").toString()).isEqualTo(owner.cabinId());

        send(delete("/api/ical/export-feeds/cabins/" + owner.cabinId()), owner, null).andExpect(status().isNoContent());
        send(delete("/api/ical/export-feeds/cabins/" + owner.cabinId()), owner, null).andExpect(status().isNoContent());
        assertThat(count(owner, "ICAL_EXPORT_TOKEN_REVOKED")).isEqualTo(1);

        assertNoSecrets(owner, feedUrl, "calendar.example.test", exportToken);
    }

    @Test
    void anotherOwnerCannotTouchAFeedAndNothingIsAudited() throws Exception {
        Owner owner = owner();
        Owner other = owner();
        String feedId = readField(send(post("/api/ical/import-feeds/cabins/" + owner.cabinId()), owner,
                "{\"url\":\"https://calendar.example.test/export/" + UUID.randomUUID() + ".ics\"}")
                .andExpect(status().isOk()).andReturn(), "id");

        send(delete("/api/ical/import-feeds/" + feedId), other, null).andExpect(status().isNotFound());
        send(post("/api/ical/export-feeds/cabins/" + owner.cabinId()), other, null).andExpect(status().isNotFound());

        assertThat(count(other, "ICAL_IMPORT_FEED_DELETED")).isZero();
        assertThat(count(other, "ICAL_EXPORT_TOKEN_ROTATED")).isZero();
        assertThat(count(owner, "ICAL_IMPORT_FEED_DELETED")).isZero();
    }

    @Test
    void messageTemplateChangesAreAuditedWithoutSubjectOrBody() throws Exception {
        Owner owner = owner();
        String id = readField(send(post("/api/message-templates"), owner, template(SUBJECT_TEXT, BODY_TEXT))
                .andExpect(status().isCreated()).andReturn(), "id");
        Map<String, Object> created = onlyEntry(owner, "MESSAGE_TEMPLATE_CREATED");
        assertThat(created.get("entity_type")).isEqualTo("MESSAGE_TEMPLATE");
        assertThat(created.get("entity_id").toString()).isEqualTo(id);
        assertThat(created.get("detail")).isEqualTo("type=D2_CONFIRMATION");

        //a second template for the same type is rejected and leaves no second entry
        send(post("/api/message-templates"), owner, template(SUBJECT_TEXT, BODY_TEXT)).andExpect(status().isConflict());
        assertThat(count(owner, "MESSAGE_TEMPLATE_CREATED")).isEqualTo(1);

        send(put("/api/message-templates/" + id), owner, template(SUBJECT_TEXT + " v2", BODY_TEXT + " v2"))
                .andExpect(status().isOk());
        assertThat(onlyEntry(owner, "MESSAGE_TEMPLATE_UPDATED").get("detail"))
                .isEqualTo("type=D2_CONFIRMATION content updated");

        send(patch("/api/message-templates/" + id + "/enabled"), owner, "{\"enabled\":false}").andExpect(status().isOk());
        send(patch("/api/message-templates/" + id + "/enabled"), owner, "{\"enabled\":true}").andExpect(status().isOk());
        assertThat(count(owner, "MESSAGE_TEMPLATE_DISABLED")).isEqualTo(1);
        assertThat(count(owner, "MESSAGE_TEMPLATE_ENABLED")).isEqualTo(1);

        assertNoSecrets(owner, SUBJECT_TEXT, BODY_TEXT);
    }

    @Test
    void anotherOwnerCannotEditATemplateAndNothingIsAudited() throws Exception {
        Owner owner = owner();
        Owner other = owner();
        String id = readField(send(post("/api/message-templates"), owner, template("subject", "<p>body</p>"))
                .andExpect(status().isCreated()).andReturn(), "id");

        send(put("/api/message-templates/" + id), other, template("hijack", "<p>hijack</p>"))
                .andExpect(status().isNotFound());
        send(patch("/api/message-templates/" + id + "/enabled"), other, "{\"enabled\":false}")
                .andExpect(status().isNotFound());

        assertThat(count(other, "MESSAGE_TEMPLATE_UPDATED")).isZero();
        assertThat(count(other, "MESSAGE_TEMPLATE_DISABLED")).isZero();
        assertThat(count(owner, "MESSAGE_TEMPLATE_UPDATED")).isZero();
    }

    @Test
    void newEntriesAppearInTheOwnerAuditEndpoint() throws Exception {
        Owner owner = owner();
        registerBox(owner.token(), newDeviceId());

        String body = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/owner/audit?from=2020-01-01T00:00:00Z&to=2100-01-01T00:00:00Z&limit=50")
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(body).contains("KEY_BOX_REGISTERED");
    }

    private Owner owner() throws Exception {
        String token = createVerifiedOwnerToken();
        publishProperty(token);
        String cabinId = createCabin(token);
        UUID ownerId = jdbc.queryForObject("select p.owner_id from cabins c join properties p on p.id = c.property_id "
                + "where c.id = ?", UUID.class, UUID.fromString(cabinId));
        return new Owner(token, cabinId, ownerId);
    }

    private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                               Owner owner, String body) throws Exception {
        request.header("Authorization", "Bearer " + owner.token());
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request);
    }

    private void assignSlotExpecting(Owner owner, String keyBoxId, int slotNumber,
                                     org.springframework.test.web.servlet.ResultMatcher expected) throws Exception {
        send(post("/api/key-boxes/" + keyBoxId + "/slots"), owner,
                "{\"slotNumber\":" + slotNumber + ",\"cabinId\":\"" + owner.cabinId() + "\"}").andExpect(expected);
    }

    private static String template(String subject, String body) {
        return "{\"type\":\"D2_CONFIRMATION\",\"subjectTemplate\":\"" + subject + "\",\"bodyTemplate\":\"" + body + "\"}";
    }

    private int count(Owner owner, String action) {
        return jdbc.queryForObject("select count(*) from owner_audit_log where owner_id = ? and action = ?",
                Integer.class, owner.ownerId(), action);
    }

    private Map<String, Object> onlyEntry(Owner owner, String action) {
        List<Map<String, Object>> rows = jdbc.queryForList("select entity_type, entity_id, detail from owner_audit_log "
                + "where owner_id = ? and action = ?", owner.ownerId(), action);
        assertThat(rows).as(action).hasSize(1);
        return rows.get(0);
    }

    private void assertNoSecrets(Owner owner, String... forbidden) {
        String all = String.join("|", jdbc.queryForList("select action || ':' || coalesce(detail, '') "
                + "from owner_audit_log where owner_id = ?", String.class, owner.ownerId()));
        for (String value : forbidden) {
            assertThat(all).doesNotContain(value);
        }
    }
}
