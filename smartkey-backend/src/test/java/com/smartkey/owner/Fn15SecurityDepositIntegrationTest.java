package com.smartkey.owner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.smartkey.privacy.GuestAnonymizationService;

class Fn15SecurityDepositIntegrationTest extends Fn15Support {

    private static final String NOTE = "secret-owner-note-about-the-guest";
    private static final Instant REPORT_FROM = Instant.now().minus(30, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);

    @Autowired
    private GuestAnonymizationService anonymization;

    @Test
    void ownerWalksADepositThroughItsLifecycleWithoutTouchingReports() throws Exception {
        Setup setup = setupAroundNow();
        String reportBefore = report(setup);
        String id = create(setup, setup.reservationId(), "200.00", null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.amount").value(200.00))
                .andExpect(jsonPath("$.withheldAmount").value(0)).andReturn().getResponse().getContentAsString();
        UUID depositId = UUID.fromString(objectMapper.readTree(id).get("id").asText());

        mvc.perform(patch("/api/security-deposits/" + depositId).header("Authorization", bearer(setup.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(null, "250.00", NOTE))).andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value(250.00));
        mvc.perform(post("/api/security-deposits/" + depositId + "/collect").header("Authorization", bearer(setup.token())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COLLECTED"))
                .andExpect(jsonPath("$.collectedAt").exists());
        settle(setup, depositId, "PARTIALLY_WITHHELD", "80.00").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIALLY_WITHHELD")).andExpect(jsonPath("$.withheldAmount").value(80.00))
                .andExpect(jsonPath("$.settledAt").exists());

        mvc.perform(get("/api/security-deposits?reservationId=" + setup.reservationId())
                        .header("Authorization", bearer(setup.token())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(depositId.toString()));
        mvc.perform(get("/api/security-deposits?status=RETURNED").header("Authorization", bearer(setup.token())))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());

        UUID ownerId = ownerIdOf(setup);
        assertThat(auditCount(ownerId, "SECURITY_DEPOSIT_CREATED")).isEqualTo(1);
        assertThat(auditCount(ownerId, "SECURITY_DEPOSIT_UPDATED")).isEqualTo(1);
        assertThat(auditCount(ownerId, "SECURITY_DEPOSIT_COLLECTED")).isEqualTo(1);
        assertThat(auditCount(ownerId, "SECURITY_DEPOSIT_SETTLED")).isEqualTo(1);
        var details = jdbc.queryForList("select detail from owner_audit_log where entity_type='SECURITY_DEPOSIT' "
                + "and entity_id=?", String.class, depositId);
        assertThat(String.join("|", details)).doesNotContain(NOTE).doesNotContain("ion popescu");
        //the booking payments and the report stay the same
        assertThat(report(setup)).isEqualTo(reportBefore);
        assertThat(jdbc.queryForObject("select count(*) from reservation_payments where reservation_id=?",
                Integer.class, UUID.fromString(setup.reservationId()))).isZero();
    }

    @Test
    void illegalTransitionsAndAmountsAreRejected() throws Exception {
        Setup setup = setupAroundNow();
        UUID depositId = createId(setup, "100.00");

        settle(setup, depositId, "RETURNED", null).andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/api/security-deposits/" + depositId + "/collect").header("Authorization", bearer(setup.token())))
                .andExpect(status().isOk());
        mvc.perform(post("/api/security-deposits/" + depositId + "/collect").header("Authorization", bearer(setup.token())))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(patch("/api/security-deposits/" + depositId).header("Authorization", bearer(setup.token()))
                        .contentType(MediaType.APPLICATION_JSON).content(body(null, "50.00", null)))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(delete("/api/security-deposits/" + depositId).header("Authorization", bearer(setup.token())))
                .andExpect(status().isUnprocessableEntity());
        settle(setup, depositId, "PARTIALLY_WITHHELD", null).andExpect(status().isUnprocessableEntity());
        settle(setup, depositId, "PARTIALLY_WITHHELD", "100.00").andExpect(status().isUnprocessableEntity());
        settle(setup, depositId, "UNKNOWN", null).andExpect(status().isUnprocessableEntity());
        settle(setup, depositId, "WITHHELD", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.withheldAmount").value(100.00));
        settle(setup, depositId, "RETURNED", null).andExpect(status().isUnprocessableEntity());

        create(setup, setup.reservationId(), "0.00", null).andExpect(status().isBadRequest());
        create(setup, setup.reservationId(), "-5", null).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select withheld_amount from security_deposits where id=?",
                java.math.BigDecimal.class, depositId)).isEqualByComparingTo("100.00");
    }

    @Test
    void returnedDepositKeepsNothingWithheldAndAPendingOneCanBeDeleted() throws Exception {
        Setup setup = setupAroundNow();
        UUID depositId = createId(setup, "100.00");
        mvc.perform(post("/api/security-deposits/" + depositId + "/collect").header("Authorization", bearer(setup.token())))
                .andExpect(status().isOk());
        settle(setup, depositId, "RETURNED", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETURNED")).andExpect(jsonPath("$.withheldAmount").value(0));

        Setup other = setupAroundNow();
        UUID pending = createId(other, "40.00");
        mvc.perform(delete("/api/security-deposits/" + pending).header("Authorization", bearer(other.token())))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select count(*) from security_deposits where id=?", Integer.class, pending)).isZero();
        assertThat(auditCount(ownerIdOf(other), "SECURITY_DEPOSIT_DELETED")).isEqualTo(1);
    }

    @Test
    void oneDepositPerReservationAndOnlyForConfirmedStays() throws Exception {
        Setup setup = setupAroundNow();
        create(setup, setup.reservationId(), "100.00", null).andExpect(status().isCreated());
        create(setup, setup.reservationId(), "100.00", null).andExpect(status().isConflict());

        for (String blocked : new String[] {"PENDING", "CANCELLED", "REJECTED"}) {
            Setup other = setupAroundNow();
            jdbc.update("update reservations set status=? where id=?", blocked, UUID.fromString(other.reservationId()));
            create(other, other.reservationId(), "100.00", null).andExpect(status().isUnprocessableEntity());
        }
    }

    @Test
    void anotherOwnerAndStaffCannotReachADeposit() throws Exception {
        Setup setup = setupAroundNow();
        String intruder = createVerifiedOwnerToken();
        String staff = acceptStaff(setup, "CLEANING");
        UUID depositId = createId(setup, "100.00");
        String auth = bearer(intruder);

        mvc.perform(get("/api/security-deposits").header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(post("/api/security-deposits").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                        .content(body(setup.reservationId(), "10.00", null))).andExpect(status().isNotFound());
        mvc.perform(patch("/api/security-deposits/" + depositId).header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content(body(null, "10.00", null)))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/security-deposits/" + depositId + "/collect").header("Authorization", auth))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/security-deposits/" + depositId + "/settle").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"outcome\":\"RETURNED\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/security-deposits/" + depositId).header("Authorization", auth))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/security-deposits").header("Authorization", bearer(staff))).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("select status from security_deposits where id=?", String.class, depositId))
                .isEqualTo("PENDING");
    }

    @Test
    void anIncidentMustBelongToTheOwnerAndTheCabin() throws Exception {
        Setup setup = setupAroundNow();
        Setup other = setupAroundNow();
        String incident = incident(setup);
        String foreign = incident(other);

        create(setup, setup.reservationId(), "100.00", foreign).andExpect(status().isNotFound());
        create(setup, setup.reservationId(), "100.00", incident).andExpect(status().isCreated())
                .andExpect(jsonPath("$.incidentId").value(incident));
    }

    @Test
    void anonymizingTheReservationClearsTheOwnerNoteButKeepsTheMoney() throws Exception {
        Setup setup = setupAroundNow();
        UUID depositId = createId(setup, "100.00");
        mvc.perform(patch("/api/security-deposits/" + depositId).header("Authorization", bearer(setup.token()))
                .contentType(MediaType.APPLICATION_JSON).content(body(null, "100.00", NOTE))).andExpect(status().isOk());

        //only a finished stay can be anonymized
        jdbc.update("update reservations set status='CHECKED_OUT', check_in_at=now() - interval '3 days', "
                + "check_out_at=now() - interval '1 day' where id=?", UUID.fromString(setup.reservationId()));
        anonymization.anonymizeForOwner(UUID.fromString(setup.reservationId()), ownerIdOf(setup));

        assertThat(jdbc.queryForObject("select owner_note from security_deposits where id=?", String.class, depositId)).isNull();
        assertThat(jdbc.queryForObject("select amount from security_deposits where id=?", java.math.BigDecimal.class,
                depositId)).isEqualByComparingTo("100.00");
    }

    private String report(Setup setup) throws Exception {
        //the response echoes the requested range, so the range is fixed and the call is repeatable
        Instant from = REPORT_FROM;
        Instant to = REPORT_FROM.plus(60, ChronoUnit.DAYS);
        return mvc.perform(get("/api/reports/summary?from=" + from + "&to=" + to)
                        .header("Authorization", bearer(setup.token())))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private String incident(Setup setup) throws Exception {
        var result = mvc.perform(post("/api/incidents").header("Authorization", bearer(setup.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cabinId\":\"" + setup.cabinId() + "\",\"title\":\"Geam spart\"}"))
                .andExpect(status().isCreated()).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private UUID createId(Setup setup, String amount) throws Exception {
        String json = create(setup, setup.reservationId(), amount, null).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(json).get("id").asText());
    }

    private ResultActions create(Setup setup, String reservationId, String amount, String incidentId) throws Exception {
        String incident = incidentId == null ? "" : ",\"incidentId\":\"" + incidentId + "\"";
        return mvc.perform(post("/api/security-deposits").header("Authorization", bearer(setup.token()))
                .contentType(MediaType.APPLICATION_JSON).content("{\"reservationId\":\"" + reservationId
                        + "\",\"amount\":" + amount + ",\"currency\":\"EUR\"" + incident + "}"));
    }

    private ResultActions settle(Setup setup, UUID id, String outcome, String withheld) throws Exception {
        String amount = withheld == null ? "" : ",\"withheldAmount\":" + withheld;
        return mvc.perform(post("/api/security-deposits/" + id + "/settle").header("Authorization", bearer(setup.token()))
                .contentType(MediaType.APPLICATION_JSON).content("{\"outcome\":\"" + outcome + "\"" + amount + "}"));
    }

    private String body(String reservationId, String amount, String note) {
        String reservation = reservationId == null ? "" : "\"reservationId\":\"" + reservationId + "\",";
        String ownerNote = note == null ? "" : ",\"ownerNote\":\"" + note + "\"";
        return "{" + reservation + "\"amount\":" + amount + ",\"currency\":\"EUR\"" + ownerNote + "}";
    }
}
