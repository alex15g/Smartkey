package com.smartkey.owner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.annotation.Autowired;

import com.smartkey.device.DeviceTestSupport;

class ExpenseIntegrationTest extends DeviceTestSupport {

    @Autowired
    private JdbcTemplate expenseJdbc;

    @Test
    void ownerCanCreateListAndDeleteExpensesOnlyForOwnedCabins() throws Exception {
        Setup setup = setupAroundNow();
        String base = "/api/expenses";
        String body = "{\"cabinId\":\"" + setup.cabinId() + "\",\"category\":\"Utilities\","
                + "\"description\":\"Heating\",\"amount\":125.50,\"currency\":\"EUR\",\"spentAt\":\""
                + LocalDate.now() + "\"}";
        var created = mvc.perform(post(base).header("Authorization", "Bearer " + setup.token())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.category").value("Utilities")).andReturn();
        String id = objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asText();

        mvc.perform(get(base).header("Authorization", "Bearer " + setup.token())
                        .param("from", LocalDate.now().minusDays(1).toString())
                        .param("to", LocalDate.now().plusDays(1).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].amount").value(125.50));

        String otherOwner = createVerifiedOwnerToken();
        mvc.perform(get(base).header("Authorization", "Bearer " + otherOwner)
                        .param("from", LocalDate.now().minusDays(1).toString())
                        .param("to", LocalDate.now().plusDays(1).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(delete(base + "/" + id).header("Authorization", "Bearer " + otherOwner))
                .andExpect(status().isNotFound());

        mvc.perform(delete(base + "/" + id).header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isOk());
        assertThat(expenseJdbc.queryForObject("select count(*) from owner_expenses where id = ?", Integer.class,
                UUID.fromString(id))).isZero();
    }

    @Test
    void expenseRejectsInvalidValuesAndForeignCabin() throws Exception {
        Setup setup = setupAroundNow();
        String invalid = "{\"cabinId\":\"" + setup.cabinId() + "\",\"category\":\"\",\"amount\":0,"
                + "\"currency\":\"EURO\",\"spentAt\":\"" + LocalDate.now() + "\"}";
        mvc.perform(post("/api/expenses").header("Authorization", "Bearer " + setup.token())
                        .contentType(MediaType.APPLICATION_JSON).content(invalid))
                .andExpect(status().isBadRequest());

        String otherOwner = createVerifiedOwnerToken();
        String foreign = "{\"cabinId\":\"" + setup.cabinId() + "\",\"category\":\"Repair\",\"amount\":10,"
                + "\"currency\":\"EUR\",\"spentAt\":\"" + LocalDate.now() + "\"}";
        mvc.perform(post("/api/expenses").header("Authorization", "Bearer " + otherOwner)
                        .contentType(MediaType.APPLICATION_JSON).content(foreign))
                .andExpect(status().isNotFound());
    }

    @Test
    void reportsIncludeCabinCostsAndCsvExport() throws Exception {
        Setup setup = setupAroundNow();
        mvc.perform(post("/api/expenses").header("Authorization", "Bearer " + setup.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cabinId\":\"" + setup.cabinId() + "\",\"category\":\"Cleaning\","
                                + "\"amount\":18.25,\"currency\":\"EUR\",\"spentAt\":\"" + LocalDate.now() + "\"}"))
                .andExpect(status().isOk());

        String from = LocalDate.now().minusDays(1).atStartOfDay().toInstant(java.time.ZoneOffset.UTC).toString();
        String to = LocalDate.now().plusDays(1).atStartOfDay().toInstant(java.time.ZoneOffset.UTC).toString();
        mvc.perform(get("/api/reports/summary").header("Authorization", "Bearer " + setup.token())
                        .param("from", from).param("to", to))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.byCabin[0].expenses").value(18.25))
                .andExpect(jsonPath("$.byCabin[0].netProfit").value(-18.25))
                .andExpect(jsonPath("$.bySource").isArray());
        mvc.perform(get("/api/reports/summary.csv").header("Authorization", "Bearer " + setup.token())
                        .param("from", from).param("to", to))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .contentTypeCompatibleWith("text/csv"));
    }

    @Test
    void reportCostsAreIsolatedBetweenOwners() throws Exception {
        Setup setup = setupAroundNow();
        String otherOwner = createVerifiedOwnerToken();
        String otherCabin = createCabin(otherOwner);
        String spentAt = LocalDate.now().toString();
        mvc.perform(post("/api/expenses").header("Authorization", "Bearer " + otherOwner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cabinId\":\"" + otherCabin + "\",\"category\":\"Private\","
                                + "\"amount\":77.00,\"currency\":\"EUR\",\"spentAt\":\"" + spentAt + "\"}"))
                .andExpect(status().isOk());

        String from = LocalDate.now().minusDays(1).atStartOfDay().toInstant(java.time.ZoneOffset.UTC).toString();
        String to = LocalDate.now().plusDays(1).atStartOfDay().toInstant(java.time.ZoneOffset.UTC).toString();
        mvc.perform(get("/api/reports/summary").header("Authorization", "Bearer " + setup.token())
                        .param("from", from).param("to", to))
                .andExpect(status().isOk()).andExpect(jsonPath("$.byCabin.length()").value(1))
                .andExpect(jsonPath("$.byCabin[0].expenses").value(0));
    }
}
