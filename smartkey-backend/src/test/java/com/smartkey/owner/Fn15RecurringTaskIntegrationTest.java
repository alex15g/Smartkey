package com.smartkey.owner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Date;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class Fn15RecurringTaskIntegrationTest extends Fn15Support {

    @Autowired
    private RecurringTaskService service;

    @Test
    void ownerCreatesEditsAndTogglesATask() throws Exception {
        Setup setup = setupAroundNow();
        LocalDate due = LocalDate.now().plusDays(10);
        String id = create(setup, setup.token(), null, 30, due).andExpect(status().isCreated())
                .andExpect(jsonPath("$.active").value(true)).andExpect(jsonPath("$.intervalDays").value(30))
                .andExpect(jsonPath("$.nextDueDate").value(due.toString()))
                .andExpect(jsonPath("$.cabinName").exists()).andReturn().getResponse().getContentAsString();
        String taskId = objectMapper.readTree(id).get("id").asText();

        mvc.perform(put("/api/recurring-tasks/" + taskId).header("Authorization", bearer(setup.token()))
                        .contentType(MediaType.APPLICATION_JSON).content(body(setup.cabinId(), null, 7, due.plusDays(1))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.intervalDays").value(7));
        mvc.perform(patch("/api/recurring-tasks/" + taskId + "/active").header("Authorization", bearer(setup.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        mvc.perform(get("/api/recurring-tasks?cabinId=" + setup.cabinId()).header("Authorization", bearer(setup.token())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].active").value(false));

        UUID ownerId = ownerIdOf(setup);
        assertThat(auditCount(ownerId, "RECURRING_TASK_CREATED")).isEqualTo(1);
        assertThat(auditCount(ownerId, "RECURRING_TASK_UPDATED")).isEqualTo(1);
        assertThat(auditCount(ownerId, "RECURRING_TASK_DEACTIVATED")).isEqualTo(1);
    }

    @Test
    void invalidTasksAreRejected() throws Exception {
        Setup setup = setupAroundNow();
        LocalDate due = LocalDate.now().plusDays(1);
        create(setup, setup.token(), null, 0, due).andExpect(status().isBadRequest());
        create(setup, setup.token(), null, 367, due).andExpect(status().isBadRequest());
        mvc.perform(post("/api/recurring-tasks").header("Authorization", bearer(setup.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cabinId\":\"" + setup.cabinId() + "\",\"title\":\" \",\"category\":\"x\","
                                + "\"currency\":\"EUR\",\"intervalDays\":7,\"nextDueDate\":\"" + due + "\"}"))
                .andExpect(status().isBadRequest());
        create(setup, setup.token(), null, 7, due, "eur").andExpect(status().isBadRequest());
    }

    @Test
    void anotherOwnerCannotUseTheCabinTheContactOrTheTask() throws Exception {
        Setup setup = setupAroundNow();
        String intruder = createVerifiedOwnerToken();
        String foreignContact = contact(intruder);
        String taskId = taskId(create(setup, setup.token(), null, 30, LocalDate.now().plusDays(5)));

        create(setup, intruder, null, 30, LocalDate.now()).andExpect(status().isNotFound());
        create(setup, setup.token(), foreignContact, 30, LocalDate.now()).andExpect(status().isNotFound());
        mvc.perform(put("/api/recurring-tasks/" + taskId).header("Authorization", bearer(intruder))
                        .contentType(MediaType.APPLICATION_JSON).content(body(setup.cabinId(), null, 7, LocalDate.now())))
                .andExpect(status().isNotFound());
        mvc.perform(patch("/api/recurring-tasks/" + taskId + "/active").header("Authorization", bearer(intruder))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/recurring-tasks").header("Authorization", bearer(intruder)))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        assertThat(jdbc.queryForObject("select active from recurring_tasks where id=?", Boolean.class,
                UUID.fromString(taskId))).isTrue();
    }

    @Test
    void aDueTaskCreatesOneTicketAndARerunCreatesNoDuplicate() throws Exception {
        Setup setup = setupAroundNow();
        String contact = contact(setup.token());
        LocalDate today = todayOf(setup);
        UUID taskId = UUID.fromString(taskId(create(setup, setup.token(), contact, 30, today)));

        service.generateDueTickets();
        service.generateDueTickets();

        assertThat(ticketCount(taskId)).isEqualTo(1);
        assertThat(nextDue(taskId)).isEqualTo(today.plusDays(30));
        var ticket = jdbc.queryForMap("select status,opened_at,due_date,contact_id,cost,created_by,cabin_id "
                + "from maintenance_tickets where recurring_task_id=?", taskId);
        assertThat(ticket.get("status")).isEqualTo("OPEN");
        assertThat(((Date) ticket.get("due_date")).toLocalDate()).isEqualTo(today);
        assertThat(((Date) ticket.get("opened_at")).toLocalDate()).isEqualTo(today);
        assertThat(ticket.get("contact_id")).isEqualTo(UUID.fromString(contact));
        assertThat(ticket.get("cost")).isNull();
        assertThat(ticket.get("cabin_id")).isEqualTo(UUID.fromString(setup.cabinId()));
        assertThat(auditCount(ownerIdOf(setup), "RECURRING_TASK_TICKET_CREATED")).isEqualTo(1);
        mvc.perform(get("/api/maintenance/tickets").header("Authorization", bearer(setup.token())))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("OPEN"));
    }

    @Test
    void futureAndInactiveTasksCreateNothing() throws Exception {
        Setup setup = setupAroundNow();
        LocalDate today = todayOf(setup);
        UUID future = UUID.fromString(taskId(create(setup, setup.token(), null, 30, today.plusDays(2))));
        UUID inactive = UUID.fromString(taskId(create(setup, setup.token(), null, 30, today)));
        mvc.perform(patch("/api/recurring-tasks/" + inactive + "/active").header("Authorization", bearer(setup.token()))
                .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}")).andExpect(status().isOk());

        service.generateDueTickets();

        assertThat(ticketCount(future)).isZero();
        assertThat(ticketCount(inactive)).isZero();
        assertThat(nextDue(future)).isEqualTo(today.plusDays(2));
        assertThat(nextDue(inactive)).isEqualTo(today);
    }

    @Test
    void missedDaysCreateOneTicketAndTheNextDueDateIsAfterToday() throws Exception {
        Setup setup = setupAroundNow();
        LocalDate today = todayOf(setup);
        UUID taskId = UUID.fromString(taskId(create(setup, setup.token(), null, 7, today)));
        jdbc.update("update recurring_tasks set next_due_date=? where id=?", Date.valueOf(today.minusDays(20)), taskId);

        service.generateDueTickets();
        service.generateDueTickets();

        assertThat(ticketCount(taskId)).isEqualTo(1);
        //20 days late with a 7 day interval: the due dates were -20, -13 and -6, so the next one is today + 1
        assertThat(nextDue(taskId)).isEqualTo(today.plusDays(1));
    }

    @Test
    void anExistingTicketForTheSameDueDateIsNotDuplicated() throws Exception {
        Setup setup = setupAroundNow();
        LocalDate today = todayOf(setup);
        UUID taskId = UUID.fromString(taskId(create(setup, setup.token(), null, 30, today)));
        service.generateDueTickets();
        jdbc.update("update recurring_tasks set next_due_date=? where id=?", Date.valueOf(today), taskId);

        service.generateDueTickets();

        assertThat(ticketCount(taskId)).isEqualTo(1);
        assertThat(nextDue(taskId)).isEqualTo(today.plusDays(30));
    }

    @Test
    void concurrentRunsCreateOneTicket() throws Exception {
        Setup setup = setupAroundNow();
        UUID taskId = UUID.fromString(taskId(create(setup, setup.token(), null, 30, todayOf(setup))));
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<Integer>> runs = List.of(service::generateDueTickets, service::generateDueTickets,
                    service::generateDueTickets, service::generateDueTickets);
            for (Future<Integer> run : pool.invokeAll(runs)) run.get();
        } finally {
            pool.shutdownNow();
        }
        assertThat(ticketCount(taskId)).isEqualTo(1);
    }

    private LocalDate todayOf(Setup setup) {
        String zone = jdbc.queryForObject("select p.timezone from cabins c join properties p on p.id=c.property_id "
                + "where c.id=?", String.class, UUID.fromString(setup.cabinId()));
        return LocalDate.now(ZoneId.of(zone));
    }

    private int ticketCount(UUID taskId) {
        return jdbc.queryForObject("select count(*) from maintenance_tickets where recurring_task_id=?", Integer.class, taskId);
    }

    private LocalDate nextDue(UUID taskId) {
        return jdbc.queryForObject("select next_due_date from recurring_tasks where id=?", Date.class, taskId).toLocalDate();
    }

    private String taskId(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .get("id").asText();
    }

    private String contact(String token) throws Exception {
        var result = mvc.perform(post("/api/trade-contacts").header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Ion\",\"trade\":\"Instalator\"}"))
                .andExpect(status().isCreated()).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private ResultActions create(Setup setup, String token, String contactId, int interval, LocalDate due) throws Exception {
        return create(setup, token, contactId, interval, due, "EUR");
    }

    private ResultActions create(Setup setup, String token, String contactId, int interval, LocalDate due,
                                 String currency) throws Exception {
        return mvc.perform(post("/api/recurring-tasks").header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(body(setup.cabinId(), contactId, interval, due, currency)));
    }

    private String body(String cabinId, String contactId, int interval, LocalDate due) {
        return body(cabinId, contactId, interval, due, "EUR");
    }

    private String body(String cabinId, String contactId, int interval, LocalDate due, String currency) {
        String contact = contactId == null ? "" : ",\"contactId\":\"" + contactId + "\"";
        return "{\"cabinId\":\"" + cabinId + "\",\"title\":\"Verificare detector fum\",\"category\":\"Inspectie\","
                + "\"currency\":\"" + currency + "\",\"intervalDays\":" + interval + ",\"nextDueDate\":\"" + due + "\""
                + contact + "}";
    }
}
