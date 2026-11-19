package com.smartkey.owner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

import com.smartkey.device.DeviceTestSupport;

//fn-14: calendar blocks, key boxes and slots, ical feeds, message templates, pricing, seasons, property and cabin edits are audited without secrets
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
    void pricingChangesAreAuditedWithOldAndNewValues() throws Exception {
        Owner owner = owner();
        String url = "/api/cabins/" + owner.cabinId() + "/pricing";

        send(put(url), owner, pricing(200)).andExpect(status().isOk());
        String first = latest(owner, "PRICING_UPDATED");
        assertThat(first).contains("currency none -> RON").contains("baseNightPrice none -> 200.00")
                .contains("longStayNights none -> 5");

        send(put(url), owner, pricing(220)).andExpect(status().isOk());
        assertThat(latest(owner, "PRICING_UPDATED")).isEqualTo("baseNightPrice 200.00 -> 220.00");
        assertThat(jdbc.queryForObject("select entity_type from owner_audit_log where owner_id = ? "
                + "and action = 'PRICING_UPDATED' limit 1", String.class, owner.ownerId())).isEqualTo("CABIN");

        //the same values again are still recorded
        send(put(url), owner, pricing(220)).andExpect(status().isOk());
        assertThat(latest(owner, "PRICING_UPDATED")).isEqualTo("no changes");
        assertThat(count(owner, "PRICING_UPDATED")).isEqualTo(3);
    }

    @Test
    void anotherOwnerCannotChangePricingAndNothingIsAudited() throws Exception {
        Owner owner = owner();
        Owner other = owner();

        send(put("/api/cabins/" + owner.cabinId() + "/pricing"), other, pricing(200)).andExpect(status().isNotFound());

        assertThat(count(owner, "PRICING_UPDATED")).isZero();
        assertThat(count(other, "PRICING_UPDATED")).isZero();
    }

    @Test
    void seasonCreateAndDeleteAreAuditedWithNameDatesAndPrices() throws Exception {
        Owner owner = owner();
        String url = "/api/cabins/" + owner.cabinId() + "/seasons";
        String season = "{\"name\":\"winter\",\"startDate\":\"2026-12-20\",\"endDate\":\"2027-01-03\","
                + "\"nightPrice\":300,\"weekendNightPrice\":400,\"minNights\":3}";
        String expected = "cabin=" + owner.cabinId() + " name=winter 2026-12-20..2027-01-03 night=300.00 "
                + "weekend=400.00 minNights=3";

        String seasonId = readField(send(post(url), owner, season).andExpect(status().isCreated()).andReturn(), "id");
        Map<String, Object> created = onlyEntry(owner, "SEASON_CREATED");
        assertThat(created.get("entity_type")).isEqualTo("SEASON");
        assertThat(created.get("entity_id").toString()).isEqualTo(seasonId);
        assertThat(created.get("detail")).isEqualTo(expected);

        //an overlapping season is rejected and leaves no entry
        send(post(url), owner, season).andExpect(status().isConflict());
        assertThat(count(owner, "SEASON_CREATED")).isEqualTo(1);

        send(delete(url + "/" + seasonId), owner, null).andExpect(status().isNoContent());
        assertThat(onlyEntry(owner, "SEASON_DELETED").get("detail")).isEqualTo(expected);
    }

    @Test
    void anotherOwnerCannotDeleteASeasonAndNothingIsAudited() throws Exception {
        Owner owner = owner();
        Owner other = owner();
        String url = "/api/cabins/" + owner.cabinId() + "/seasons";
        String seasonId = readField(send(post(url), owner, "{\"name\":\"summer\",\"startDate\":\"2027-06-01\","
                + "\"endDate\":\"2027-09-01\",\"nightPrice\":250}").andExpect(status().isCreated()).andReturn(), "id");
        assertThat(onlyEntry(owner, "SEASON_CREATED").get("detail")).asString()
                .endsWith("night=250.00 weekend=none minNights=none");

        send(delete(url + "/" + seasonId), other, null).andExpect(status().isNotFound());

        assertThat(count(owner, "SEASON_DELETED")).isZero();
        assertThat(count(other, "SEASON_DELETED")).isZero();
    }

    @Test
    void propertyProfileEditsAreAuditedWithoutPersonalDataOrInstructions() throws Exception {
        Owner owner = owner();
        String slug = readField(send(get("/api/properties/me/public-profile"), owner, null)
                .andExpect(status().isOk()).andReturn(), "slug");
        assertThat(count(owner, "PROPERTY_PROFILE_UPDATED")).isEqualTo(1);

        String changed = profile(slug, "16:00:00", "other@example.test", "secret-description-4711", true,
                "pay by iban RO49SECRET4711");
        send(put("/api/properties/me/public-profile"), owner, changed).andExpect(status().isOk());

        Map<String, Object> entry = jdbc.queryForList("select entity_type, entity_id, detail from owner_audit_log "
                + "where owner_id = ? and action = 'PROPERTY_PROFILE_UPDATED' order by created_at desc limit 1",
                owner.ownerId()).get(0);
        String detail = (String) entry.get("detail");
        assertThat(entry.get("entity_type")).isEqualTo("PROPERTY");
        assertThat(entry.get("entity_id")).isEqualTo(jdbc.queryForObject(
                "select id from properties where owner_id = ?", UUID.class, owner.ownerId()));
        assertThat(detail).contains("checkInTime 15:00 -> 16:00").contains("description").contains("publicEmail")
                .contains("payment.CASH instructions").contains("payment.BANK_TRANSFER enabled false -> true");
        assertNoSecrets(owner, "secret-description-4711", "other@example.test", "host@example.test", "RO49SECRET4711");

        //the same profile again is still recorded
        send(put("/api/properties/me/public-profile"), owner, changed).andExpect(status().isOk());
        assertThat(latest(owner, "PROPERTY_PROFILE_UPDATED")).isEqualTo("no changes");

        //a slug already used by another property is rejected and leaves no entry
        Owner other = owner();
        String otherSlug = readField(send(get("/api/properties/me/public-profile"), other, null)
                .andExpect(status().isOk()).andReturn(), "slug");
        int before = count(owner, "PROPERTY_PROFILE_UPDATED");
        send(put("/api/properties/me/public-profile"), owner, profile(otherSlug, "16:00:00", "a@example.test", "x",
                true, "pay")).andExpect(status().isConflict());
        assertThat(count(owner, "PROPERTY_PROFILE_UPDATED")).isEqualTo(before);
    }

    @Test
    void cabinCreateUpdateAndDeactivateAreAudited() throws Exception {
        Owner owner = owner();
        Map<String, Object> created = onlyEntry(owner, "CABIN_CREATED");
        assertThat(created.get("entity_type")).isEqualTo("CABIN");
        assertThat(created.get("entity_id").toString()).isEqualTo(owner.cabinId());
        assertThat(created.get("detail")).isEqualTo("name=cabana lac capacity=4 featured=true");

        send(put("/api/cabins/" + owner.cabinId()), owner, cabin("cabana mare", "secret-description-4711", 6))
                .andExpect(status().isOk());
        assertThat(onlyEntry(owner, "CABIN_UPDATED").get("detail"))
                .isEqualTo("name cabana lac -> cabana mare; capacity 4 -> 6; description");
        assertNoSecrets(owner, "secret-description-4711", "Fara fumat");

        send(put("/api/cabins/" + owner.cabinId()), owner, cabin("cabana mare", "secret-description-4711", 6))
                .andExpect(status().isOk());
        assertThat(latest(owner, "CABIN_UPDATED")).isEqualTo("no changes");

        send(post("/api/cabins/" + owner.cabinId() + "/deactivate"), owner, null).andExpect(status().isOk());
        send(post("/api/cabins/" + owner.cabinId() + "/deactivate"), owner, null).andExpect(status().isOk());
        assertThat(onlyEntry(owner, "CABIN_DEACTIVATED").get("detail")).isEqualTo("active true -> false");
    }

    @Test
    void anotherOwnerCannotEditACabinAndNothingIsAudited() throws Exception {
        Owner owner = owner();
        Owner other = owner();

        send(put("/api/cabins/" + owner.cabinId()), other, cabin("hijack", "hijack", 2)).andExpect(status().isNotFound());
        send(post("/api/cabins/" + owner.cabinId() + "/deactivate"), other, null).andExpect(status().isNotFound());

        assertThat(count(owner, "CABIN_UPDATED")).isZero();
        assertThat(count(other, "CABIN_UPDATED")).isZero();
        assertThat(count(owner, "CABIN_DEACTIVATED")).isZero();
        assertThat(count(other, "CABIN_DEACTIVATED")).isZero();
    }

    @Test
    void cabinPhotoChangesAreAuditedWithoutFileNames() throws Exception {
        Owner owner = owner();
        String first = upload(owner, "secret-name-4711.png");
        String second = upload(owner, "secret-name-4712.png");
        assertThat(count(owner, "CABIN_PHOTO_ADDED")).isEqualTo(2);
        List<String> added = jdbc.queryForList("select detail from owner_audit_log where owner_id = ? "
                + "and action = 'CABIN_PHOTO_ADDED' order by created_at", String.class, owner.ownerId());
        assertThat(added).containsExactly("cabin=" + owner.cabinId() + " photos=1",
                "cabin=" + owner.cabinId() + " photos=2");

        send(put("/api/cabins/" + owner.cabinId() + "/images/order"), owner,
                "{\"photoIds\":[\"" + second + "\",\"" + first + "\"]}").andExpect(status().isOk());
        Map<String, Object> reordered = onlyEntry(owner, "CABIN_PHOTOS_REORDERED");
        assertThat(reordered.get("entity_id").toString()).isEqualTo(owner.cabinId());
        assertThat(reordered.get("detail")).isEqualTo("photos=2");

        send(delete("/api/cabins/" + owner.cabinId() + "/images/" + first), owner, null)
                .andExpect(status().isNoContent());
        Map<String, Object> deleted = onlyEntry(owner, "CABIN_PHOTO_DELETED");
        assertThat(deleted.get("entity_type")).isEqualTo("CABIN_PHOTO");
        assertThat(deleted.get("entity_id").toString()).isEqualTo(first);
        assertThat(deleted.get("detail")).isEqualTo("cabin=" + owner.cabinId() + " photos=1");
        assertNoSecrets(owner, "secret-name-471", ".png");
    }

    @Test
    void anotherOwnerCannotTouchCabinPhotosAndNothingIsAudited() throws Exception {
        Owner owner = owner();
        Owner other = owner();
        String photoId = upload(owner, "photo.png");

        send(multipart("/api/cabins/" + owner.cabinId() + "/images").file(png("x.png")), other, null)
                .andExpect(status().isNotFound());
        send(delete("/api/cabins/" + owner.cabinId() + "/images/" + photoId), other, null)
                .andExpect(status().isNotFound());

        assertThat(count(other, "CABIN_PHOTO_ADDED")).isZero();
        assertThat(count(other, "CABIN_PHOTO_DELETED")).isZero();
        assertThat(count(owner, "CABIN_PHOTO_DELETED")).isZero();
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

    private static String pricing(int baseNightPrice) {
        return "{\"currency\":\"RON\",\"baseNightPrice\":" + baseNightPrice + ",\"weekendNightPrice\":250,"
                + "\"cleaningFee\":100,\"extraGuestFee\":30,\"includedGuests\":2,\"minNights\":1,"
                + "\"longStayNights\":5,\"longStayDiscountPercent\":10}";
    }

    private static String cabin(String name, String description, int capacity) {
        return "{\"name\":\"" + name + "\",\"description\":\"" + description + "\",\"capacity\":" + capacity
                + ",\"houseRules\":\"Fara fumat\",\"facilities\":[\"Wi-Fi\"],\"featured\":true}";
    }

    private static String profile(String slug, String checkIn, String email, String description, boolean bankEnabled,
                                  String cashInstructions) {
        return """
                {"slug":"%s","name":"Test Property","description":"%s","location":"Brasov","publicEmail":"%s",
                 "publicPhone":"","publicVisible":true,"checkInTime":"%s","checkOutTime":"11:00:00",
                 "timezone":"Europe/Bucharest","currency":"EUR","termsVersion":"terms-1","termsText":"Test terms",
                 "cancellationPolicyVersion":"cancel-1","cancellationPolicy":"Test cancellation policy",
                 "guestCancellationEnabled":true,"cancellationDeadlineHours":24,"paymentMethods":[
                   {"method":"CASH","enabled":true,"instructions":"%s"},
                   {"method":"BANK_TRANSFER","enabled":%s,"instructions":"%s"},
                   {"method":"REVOLUT","enabled":false,"instructions":""}]}
                """.formatted(slug, description, email, checkIn, cashInstructions.isEmpty() ? "Pay" : cashInstructions,
                bankEnabled, bankEnabled ? "iban transfer" : "");
    }

    private static MockMultipartFile png(String fileName) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(8, 6, BufferedImage.TYPE_INT_ARGB), "png", output);
        return new MockMultipartFile("file", fileName, "image/png", output.toByteArray());
    }

    private String upload(Owner owner, String fileName) throws Exception {
        return readField(send(multipart("/api/cabins/" + owner.cabinId() + "/images").file(png(fileName)), owner, null)
                .andExpect(status().isCreated()).andReturn(), "id");
    }

    private String latest(Owner owner, String action) {
        return jdbc.queryForObject("select detail from owner_audit_log where owner_id = ? and action = ? "
                + "order by created_at desc, id desc limit 1", String.class, owner.ownerId(), action);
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
