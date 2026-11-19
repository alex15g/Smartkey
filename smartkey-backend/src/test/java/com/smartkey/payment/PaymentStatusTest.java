package com.smartkey.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

class PaymentStatusTest {

    private static final BigDecimal TOTAL = new BigDecimal("500.00");
    private static final BigDecimal DEPOSIT = new BigDecimal("150.00");

    @Test
    void nothingPaidIsNotRecordedWithOrWithoutDeposit() {
        assertThat(PaymentService.statusFor(BigDecimal.ZERO, null, TOTAL)).isEqualTo("NOT_RECORDED");
        assertThat(PaymentService.statusFor(BigDecimal.ZERO, DEPOSIT, TOTAL)).isEqualTo("NOT_RECORDED");
    }

    @Test
    void lessThanTheDepositIsPartial() {
        assertThat(PaymentService.statusFor(new BigDecimal("149.99"), DEPOSIT, TOTAL)).isEqualTo("PARTIAL");
    }

    @Test
    void theDepositAmountAndUpToTheTotalIsDepositPaid() {
        assertThat(PaymentService.statusFor(DEPOSIT, DEPOSIT, TOTAL)).isEqualTo("DEPOSIT_PAID");
        assertThat(PaymentService.statusFor(new BigDecimal("499.99"), DEPOSIT, TOTAL)).isEqualTo("DEPOSIT_PAID");
    }

    @Test
    void theFullTotalIsPaid() {
        assertThat(PaymentService.statusFor(TOTAL, DEPOSIT, TOTAL)).isEqualTo("PAID");
        assertThat(PaymentService.statusFor(TOTAL, null, TOTAL)).isEqualTo("PAID");
    }

    @Test
    void withoutDepositAnyPartialAmountIsPartial() {
        assertThat(PaymentService.statusFor(new BigDecimal("10.00"), null, TOTAL)).isEqualTo("PARTIAL");
    }

    @Test
    void aDepositEqualToTheTotalEndsAsPaid() {
        assertThat(PaymentService.statusFor(TOTAL, TOTAL, TOTAL)).isEqualTo("PAID");
    }
}
