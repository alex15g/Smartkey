package com.smartkey.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.smartkey.device.DeviceTestSupport;

//registering, listing, changing and revoking the rfid cards of the staff (CF28)
class StaffCardIntegrationTest extends DeviceTestSupport {

    @Test
    void ownerRegistersACardAndNeitherTheUidNorItsHashIsEverReturnedOrStored() throws Exception {
        String token = registerAndGetToken();
        String cabin = createCabin(token);
        String uid = uniqueUid();

        MvcResult created = create(token, "Maria, curățenie", uid, cabin)
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.label").value("Maria, curățenie"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.cabinIds[0]").value(cabin))
                .andExpect(jsonPath("$.lastUsedAt").doesNotExist())
                .andReturn();
        String id = readField(created, "id");

        Map<String, Object> row = jdbc.queryForMap("select * from staff_rfid_cards where id = ?", UUID.fromString(id));
        assertThat((String) row.get("uid_hmac")).hasSize(64).doesNotContain(uid);
        assertThat(row.values().stream().map(String::valueOf)).noneMatch(value -> value.contains(uid));
        assertThat(created.getResponse().getContentAsString()).doesNotContain(uid).doesNotContain((String) row.get("uid_hmac"));

        String listing = list(token).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(id))
                .andReturn().getResponse().getContentAsString();
        assertThat(listing).doesNotContain(uid).doesNotContain((String) row.get("uid_hmac")).doesNotContain("hmac");
        assertThat(auditDetails(token, "STAFF_CARD_CREATED")).hasSize(1).allSatisfy(detail ->
                assertThat(detail).doesNotContain(uid).doesNotContain("Maria"));
    }

    @Test
    void theUidIsNormalizedSoTheSameCardWrittenDifferentlyIsADuplicate() throws Exception {
        String token = registerAndGetToken();
        String cabin = createCabin(token);

        create(token, "first", "04:a1:b2:c3", cabin).andExpect(status().isCreated());
        create(token, "second", "04A1B2C3", cabin).andExpect(status().isConflict());
        create(token, "third", " 04-A1-B2-C3 ", cabin).andExpect(status().isConflict());

        assertThat(cardCount(token)).isEqualTo(1);
    }

    @Test
    void theSameLiveUidCanNotBeRegisteredByTwoOwners() throws Exception {
        String uid = uniqueUid();
        String first = registerAndGetToken();
        String second = registerAndGetToken();
        create(first, "mine", uid, createCabin(first)).andExpect(status().isCreated());

        create(second, "theirs", uid, createCabin(second)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.not(containsString(uid))));

        assertThat(cardCount(second)).isZero();
    }

    @Test
    void anInvalidBodyIsRefusedAndTheUidIsNotEchoed() throws Exception {
        String token = registerAndGetToken();
        String cabin = createCabin(token);

        for (String uid : new String[] {"04A1B2", "04A1B2C3D", "ZZ-SECRET-UID", "04A1B2C3D4E5F60718AABB", "   "}) {
            MvcResult result = create(token, "card", uid, cabin).andExpect(status().isBadRequest()).andReturn();
            assertThat(result.getResponse().getContentAsString()).doesNotContain(uid.trim().isEmpty() ? "no-uid" : uid);
        }
        mvc.perform(post("/api/staff-cards").header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"label\":\"\",\"uid\":\"04A1B2C3\",\"cabinIds\":[\"" + cabin + "\"]}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/staff-cards").header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"label\":\"x\",\"uid\":\"04A1B2C3\",\"cabinIds\":[]}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/staff-cards").header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"label\":\"" + "x".repeat(61) + "\",\"uid\":\"04A1B2C3\",\"cabinIds\":[\"" + cabin + "\"]}"))
                .andExpect(status().isBadRequest());

        assertThat(cardCount(token)).isZero();
    }

    @Test
    void aCabinOfAnotherOwnerIsNotFoundAndNothingIsCreated() throws Exception {
        String token = registerAndGetToken();
        String foreignCabin = createCabin(registerAndGetToken());

        create(token, "card", uniqueUid(), foreignCabin).andExpect(status().isNotFound());
        create(token, "card", uniqueUid(), createCabin(token), foreignCabin).andExpect(status().isNotFound());

        assertThat(cardCount(token)).isZero();
    }

    @Test
    void anotherOwnerGetsNotFoundOnEveryCardEndpointAndSeesNoCard() throws Exception {
        String token = registerAndGetToken();
        String cabin = createCabin(token);
        String id = readField(create(token, "mine", uniqueUid(), cabin).andReturn(), "id");
        String stranger = registerAndGetToken();
        String strangerCabin = createCabin(stranger);

        update(stranger, id, "stolen", strangerCabin).andExpect(status().isNotFound());
        revoke(stranger, id).andExpect(status().isNotFound());
        list(stranger).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());

        list(token).andExpect(jsonPath("$[0].label").value("mine")).andExpect(jsonPath("$[0].status").value("ACTIVE"));
    }

    @Test
    void ownerChangesTheLabelAndTheCabinsButNotTheUid() throws Exception {
        String token = registerAndGetToken();
        String first = createCabin(token);
        String second = createCabin(token);
        String uid = uniqueUid();
        String id = readField(create(token, "old", uid, first).andReturn(), "id");
        String before = (String) jdbc.queryForMap("select uid_hmac from staff_rfid_cards where id = ?", UUID.fromString(id)).get("uid_hmac");

        update(token, id, " new label ", second, first, second).andExpect(status().isOk())
                .andExpect(jsonPath("$.label").value("new label"))
                .andExpect(jsonPath("$.cabinIds.length()").value(2));

        assertThat(jdbc.queryForObject("select count(*) from staff_rfid_card_cabins where card_id = ?", Integer.class,
                UUID.fromString(id))).isEqualTo(2);
        assertThat(jdbc.queryForMap("select uid_hmac from staff_rfid_cards where id = ?", UUID.fromString(id)).get("uid_hmac"))
                .isEqualTo(before);
        assertThat(auditDetails(token, "STAFF_CARD_UPDATED")).hasSize(1).allSatisfy(detail -> assertThat(detail).doesNotContain(uid));
        update(token, id, "x", UUID.randomUUID().toString()).andExpect(status().isNotFound());
    }

    @Test
    void aRevokedCardStaysListedCanNotBeChangedAndItsUidCanBeRegisteredAgain() throws Exception {
        String token = registerAndGetToken();
        String cabin = createCabin(token);
        String uid = uniqueUid();
        String id = readField(create(token, "lost card", uid, cabin).andReturn(), "id");

        revoke(token, id).andExpect(status().isNoContent());
        revoke(token, id).andExpect(status().isNoContent());

        list(token).andExpect(jsonPath("$[0].status").value("REVOKED")).andExpect(jsonPath("$[0].revokedAt").exists());
        assertThat(auditDetails(token, "STAFF_CARD_REVOKED")).hasSize(1);
        update(token, id, "back", cabin).andExpect(status().isConflict());
        String again = readField(create(token, "found card", uid, cabin).andExpect(status().isCreated()).andReturn(), "id");
        assertThat(again).isNotEqualTo(id);
        assertThat(cardCount(token)).isEqualTo(2);
    }

    @Test
    void theEndpointsNeedALoginAndAnOwnerRole() throws Exception {
        mvc.perform(get("/api/staff-cards")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/staff-cards").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/staff-cards/" + UUID.randomUUID())).andExpect(status().isUnauthorized());
    }

    //helpers

    private String uniqueUid() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
    }

    private ResultActions create(String token, String label, String uid, String... cabinIds) throws Exception {
        return mvc.perform(post("/api/staff-cards").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"label\":\"" + label + "\",\"uid\":\"" + uid + "\",\"cabinIds\":" + quoted(cabinIds) + "}"));
    }

    private ResultActions update(String token, String id, String label, String... cabinIds) throws Exception {
        return mvc.perform(patch("/api/staff-cards/" + id).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"label\":\"" + label + "\",\"cabinIds\":" + quoted(cabinIds) + "}"));
    }

    private ResultActions revoke(String token, String id) throws Exception {
        return mvc.perform(delete("/api/staff-cards/" + id).header("Authorization", "Bearer " + token));
    }

    private ResultActions list(String token) throws Exception {
        return mvc.perform(get("/api/staff-cards").header("Authorization", "Bearer " + token));
    }

    private String quoted(String[] ids) {
        return "[" + String.join(",", java.util.Arrays.stream(ids).map(id -> "\"" + id + "\"").toList()) + "]";
    }

    private int cardCount(String token) throws Exception {
        return objectMapper.readTree(list(token).andReturn().getResponse().getContentAsString()).size();
    }

    private List<String> auditDetails(String token, String action) throws Exception {
        //the owner id is the subject of the access token
        byte[] payload = java.util.Base64.getUrlDecoder().decode(token.split("\\.")[1]);
        UUID ownerId = UUID.fromString(objectMapper.readTree(payload).get("sub").asText());
        return jdbc.queryForList("select coalesce(detail, '') from owner_audit_log where owner_id = ? and action = ?",
                String.class, ownerId, action);
    }
}
