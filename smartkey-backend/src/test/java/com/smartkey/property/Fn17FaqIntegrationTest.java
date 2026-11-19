package com.smartkey.property;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import com.fasterxml.jackson.databind.JsonNode;

//a18: the faq is edited by the owner and published on the public property endpoint
class Fn17FaqIntegrationTest extends Fn17Support {

    @Test
    void ownerManagesTheFaqAndTheVisitorSeesItInOrder() throws Exception {
        String owner = registerAndGetToken();
        String slug = publishProperty(owner);
        String second = create(owner, "Se accepta animale?", "Da, cu acord prealabil.", 2);
        String first = create(owner, "Cat este parcarea?", "Gratuita.", 1);

        mvc.perform(get("/api/faq").header("Authorization", bearer(owner))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(first)).andExpect(jsonPath("$[1].id").value(second));
        mvc.perform(get("/api/public/properties/" + slug)).andExpect(status().isOk())
                .andExpect(jsonPath("$.faq.length()").value(2))
                .andExpect(jsonPath("$.faq[0].question").value("Cat este parcarea?"))
                .andExpect(jsonPath("$.faq[1].answer").value("Da, cu acord prealabil."))
                .andExpect(jsonPath("$.faq[0].id").doesNotExist());

        mvc.perform(put("/api/faq/" + first).header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"Parcare?\",\"answer\":\"Platita.\",\"sortOrder\":3}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.question").value("Parcare?"));
        mvc.perform(delete("/api/faq/" + second).header("Authorization", bearer(owner)))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/public/properties/" + slug)).andExpect(jsonPath("$.faq.length()").value(1))
                .andExpect(jsonPath("$.faq[0].answer").value("Platita."));

        assertThat(jdbc.queryForObject("select count(*) from owner_audit_log where action like 'FAQ_ITEM%' "
                + "and (detail like ? or detail like ?)", Integer.class, "%Platita%", "%parcarea%")).isZero();
        assertThat(jdbc.queryForObject("select detail from owner_audit_log where action = 'FAQ_ITEM_UPDATED' "
                + "and entity_id = ?", String.class, UUID.fromString(first))).contains("question").contains("answer");
    }

    @Test
    void anotherOwnerCannotReadChangeOrDeleteTheFaq() throws Exception {
        String owner = registerAndGetToken();
        publishProperty(owner);
        String id = create(owner, "Intrebare", "Raspuns", 0);
        String intruder = registerAndGetToken();
        publishProperty(intruder);

        mvc.perform(get("/api/faq").header("Authorization", bearer(intruder)))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(put("/api/faq/" + id).header("Authorization", bearer(intruder))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"x\",\"answer\":\"y\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/faq/" + id).header("Authorization", bearer(intruder)))
                .andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select answer from property_faq_items where id = ?", String.class,
                UUID.fromString(id))).isEqualTo("Raspuns");
    }

    @Test
    void invalidItemsAreRejected() throws Exception {
        String owner = registerAndGetToken();
        publishProperty(owner);
        mvc.perform(post("/api/faq").header("Authorization", bearer(owner)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\" \",\"answer\":\"y\"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/faq").header("Authorization", bearer(owner)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"" + "q".repeat(201) + "\",\"answer\":\"y\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/faq").contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"q\",\"answer\":\"y\"}")).andExpect(status().isUnauthorized());
    }

    @Test
    void publicPropertyListHasOnlyVisiblePropertiesWithSlugAndDate() throws Exception {
        String visibleOwner = registerAndGetToken();
        String visible = publishProperty(visibleOwner);
        String hiddenOwner = registerAndGetToken();
        String hidden = publishProperty(hiddenOwner);
        jdbc.update("update properties set public_visible = false where slug = ?", hidden);
        Timestamp before = jdbc.queryForObject("select updated_at from properties where slug = ?", Timestamp.class,
                visible);

        JsonNode list = json(mvc.perform(get("/api/public/properties")).andExpect(status().isOk()).andReturn());
        boolean found = false;
        for (JsonNode item : list) {
            assertThat(item.size()).isEqualTo(2);
            assertThat(item.has("slug")).isTrue();
            assertThat(item.has("updatedAt")).isTrue();
            assertThat(item.get("slug").asText()).isNotEqualTo(hidden);
            found |= item.get("slug").asText().equals(visible);
        }
        assertThat(found).isTrue();

        //a faq change moves the date a crawler sees
        create(visibleOwner, "Intrebare", "Raspuns", 0);
        Timestamp after = jdbc.queryForObject("select updated_at from properties where slug = ?", Timestamp.class,
                visible);
        assertThat(after).isAfter(before);
    }

    private String create(String token, String question, String answer, int order) throws Exception {
        var result = mvc.perform(post("/api/faq").header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"" + question + "\",\"answer\":\"" + answer + "\",\"sortOrder\":"
                                + order + "}"))
                .andExpect(status().isCreated()).andReturn();
        return json(result).get("id").asText();
    }
}
