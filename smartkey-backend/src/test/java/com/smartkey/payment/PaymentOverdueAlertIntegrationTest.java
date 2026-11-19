package com.smartkey.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.smartkey.owner.OwnerPaymentWatchdog;

//the due dates are far in the future so no other test or scheduler run can alert for them
class PaymentOverdueAlertIntegrationTest extends PaymentFlowSupport {

    private static final String DEPOSIT_DUE = "2099-01-10T10:00:00Z";
    private static final String BALANCE_DUE = "2099-02-10T10:00:00Z";

    @Autowired
    private OwnerPaymentWatchdog watchdog;

    @Test
    void anOverdueDepositAlertsTheOwnerOncePerDueDate() throws Exception {
        Stay stay = pricedStay();
        UUID ownerId = ownerOf(stay);
        terms(stay, "100.00", "\"" + DEPOSIT_DUE + "\"", "null").andExpect(status().isOk());

        watchdog.notifyOverduePayments(Instant.parse("2099-01-10T09:59:00Z"));
        assertThat(alerts(ownerId)).isZero();

        watchdog.notifyOverduePayments(Instant.parse("2099-01-10T10:01:00Z"));
        watchdog.notifyOverduePayments(Instant.parse("2099-01-11T10:00:00Z"));
        assertThat(alerts(ownerId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select title from owner_notifications where owner_id = ? "
                + "and category = 'PAYMENT_OVERDUE'", String.class, ownerId)).isEqualTo("Avans restant");
        String body = jdbc.queryForObject("select body from owner_notifications where owner_id = ? "
                + "and category = 'PAYMENT_OVERDUE'", String.class, ownerId);
        assertThat(body).contains("ion popescu").contains("100").contains("RON").doesNotContain("@");

        //a new due date is a new alert
        terms(stay, "100.00", "\"2099-01-20T10:00:00Z\"", "null").andExpect(status().isOk());
        watchdog.notifyOverduePayments(Instant.parse("2099-01-21T10:00:00Z"));
        assertThat(alerts(ownerId)).isEqualTo(2);
    }

    @Test
    void theBalanceAlertsSeparatelyFromTheDeposit() throws Exception {
        Stay stay = pricedStay();
        UUID ownerId = ownerOf(stay);
        terms(stay, "100.00", "\"" + DEPOSIT_DUE + "\"", "\"" + BALANCE_DUE + "\"").andExpect(status().isOk());
        pay(stay, "100.00");

        //the deposit is paid, only the balance is open
        watchdog.notifyOverduePayments(Instant.parse("2099-02-11T10:00:00Z"));
        assertThat(alerts(ownerId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select title from owner_notifications where owner_id = ? "
                + "and category = 'PAYMENT_OVERDUE'", String.class, ownerId)).isEqualTo("Sold restant");
    }

    @Test
    void paidCancelledAndOtherOwnersReservationsDoNotAlert() throws Exception {
        Stay paid = pricedStay();
        terms(paid, "null", "null", "\"" + BALANCE_DUE + "\"").andExpect(status().isOk());
        pay(paid, paid.total().toPlainString());

        Stay cancelled = pricedStay();
        terms(cancelled, "100.00", "\"" + DEPOSIT_DUE + "\"", "\"" + BALANCE_DUE + "\"").andExpect(status().isOk());
        cancel(cancelled);

        Stay idle = pricedStay();
        watchdog.notifyOverduePayments(Instant.parse("2099-03-01T10:00:00Z"));

        assertThat(alerts(ownerOf(paid))).isZero();
        assertThat(alerts(ownerOf(cancelled))).isZero();
        assertThat(alerts(ownerOf(idle))).isZero();
    }

    @Test
    void aRefundThatReopensTheBalanceAlertsAfterTheDueDate() throws Exception {
        Stay stay = pricedStay();
        UUID ownerId = ownerOf(stay);
        terms(stay, "null", "null", "\"" + BALANCE_DUE + "\"").andExpect(status().isOk());
        pay(stay, stay.total().toPlainString());
        watchdog.notifyOverduePayments(Instant.parse("2099-02-11T10:00:00Z"));
        assertThat(alerts(ownerId)).isZero();

        refund(stay, "50.00").andExpect(status().isOk());
        watchdog.notifyOverduePayments(Instant.parse("2099-02-11T10:00:00Z"));
        assertThat(alerts(ownerId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select body from owner_notifications where owner_id = ? "
                + "and category = 'PAYMENT_OVERDUE'", String.class, ownerId)).contains("50.00 RON");
    }

    private int alerts(UUID ownerId) {
        return jdbc.queryForObject("select count(*) from owner_notifications where owner_id = ? "
                + "and category = 'PAYMENT_OVERDUE'", Integer.class, ownerId);
    }
}
