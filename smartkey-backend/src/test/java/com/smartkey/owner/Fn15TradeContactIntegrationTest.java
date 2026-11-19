package com.smartkey.owner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class Fn15TradeContactIntegrationTest extends Fn15Support {

    @Test
    void ownerManagesTheDirectoryAndDeactivationKeepsTheEntry() throws Exception {
        String owner = registerAndGetToken();
        String id = create(owner, "Ion Instalator", "Instalator");

        mvc.perform(put("/api/trade-contacts/" + id).header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Ion I.\",\"trade\":\"Instalator\",\"phone\":\"0700000000\","
                                + "\"email\":\"ion@example.test\",\"notes\":\"weekend\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Ion I."))
                .andExpect(jsonPath("$.phone").value("0700000000")).andExpect(jsonPath("$.active").value(true));
        mvc.perform(delete("/api/trade-contacts/" + id).header("Authorization", bearer(owner)))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/trade-contacts").header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(id))
                .andExpect(jsonPath("$[0].active").value(false));
    }

    @Test
    void anotherOwnerCannotReadChangeOrDeactivateAContact() throws Exception {
        String owner = registerAndGetToken();
        String intruder = registerAndGetToken();
        String id = create(owner, "Maria Electrician", "Electrician");

        mvc.perform(get("/api/trade-contacts").header("Authorization", bearer(intruder)))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(put("/api/trade-contacts/" + id).header("Authorization", bearer(intruder))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"X\",\"trade\":\"Y\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/trade-contacts/" + id).header("Authorization", bearer(intruder)))
                .andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select name from trade_contacts where id=?", String.class, UUID.fromString(id)))
                .isEqualTo("Maria Electrician");
    }

    @Test
    void invalidContactsAreRejected() throws Exception {
        String owner = registerAndGetToken();
        mvc.perform(post("/api/trade-contacts").header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\" \",\"trade\":\"x\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/trade-contacts").header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"A\",\"trade\":\"x\",\"email\":\"not-an-email\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void maintenanceTicketsCarryAnOptionalOwnContact() throws Exception {
        Setup setup = setupAroundNow();
        String intruder = createVerifiedOwnerToken();
        String contact = create(setup.token(), "Vasile Zugrav", "Zugrav");
        String foreign = create(intruder, "Alt Meserias", "Zugrav");

        var withContact = mvc.perform(post("/api/maintenance/tickets").header("Authorization", bearer(setup.token()))
                        .contentType(MediaType.APPLICATION_JSON).content(ticket(setup, contact)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.contactId").value(contact)).andReturn();
        String ticketId = objectMapper.readTree(withContact.getResponse().getContentAsString()).get("id").asText();
        mvc.perform(post("/api/maintenance/tickets").header("Authorization", bearer(setup.token()))
                        .contentType(MediaType.APPLICATION_JSON).content(ticket(setup, foreign)))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/maintenance/tickets").header("Authorization", bearer(setup.token()))
                        .contentType(MediaType.APPLICATION_JSON).content(ticket(setup, null)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.contactId").doesNotExist());

        mvc.perform(get("/api/maintenance/tickets").header("Authorization", bearer(setup.token())))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.id == '" + ticketId + "')].contactId").value(contact));
        mvc.perform(patch("/api/maintenance/tickets/" + ticketId).header("Authorization", bearer(setup.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"IN_PROGRESS\",\"description\":\"d\",\"contactId\":\"" + foreign + "\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(patch("/api/maintenance/tickets/" + ticketId).header("Authorization", bearer(setup.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"IN_PROGRESS\",\"description\":\"d\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.contactId").doesNotExist());
    }

    private String ticket(Setup setup, String contactId) {
        String contact = contactId == null ? "" : ",\"contactId\":\"" + contactId + "\"";
        return "{\"cabinId\":\"" + setup.cabinId() + "\",\"title\":\"Zugraveala\",\"category\":\"Mobilier\","
                + "\"currency\":\"EUR\",\"openedAt\":\"" + LocalDate.now() + "\"" + contact + "}";
    }

    private String create(String token, String name, String trade) throws Exception {
        var result = mvc.perform(post("/api/trade-contacts").header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"trade\":\"" + trade + "\"}"))
                .andExpect(status().isCreated()).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }
}
