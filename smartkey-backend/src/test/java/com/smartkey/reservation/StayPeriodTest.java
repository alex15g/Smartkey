package com.smartkey.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.smartkey.reservation.domain.StayPeriod;
import com.smartkey.shared.error.BusinessRuleException;

class StayPeriodTest {

    private static final Instant DAY_1 = Instant.parse("2026-12-01T14:00:00Z");
    private static final Instant DAY_3 = Instant.parse("2026-12-03T11:00:00Z");
    private static final Instant DAY_5 = Instant.parse("2026-12-05T11:00:00Z");

    @Test
    void rejectsCheckOutBeforeCheckIn() {
        assertThatThrownBy(() -> new StayPeriod(DAY_3, DAY_1)).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void rejectsEmptyPeriod() {
        assertThatThrownBy(() -> new StayPeriod(DAY_1, DAY_1)).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void overlappingPeriodsAreDetected() {
        StayPeriod first = new StayPeriod(DAY_1, DAY_5);
        StayPeriod second = new StayPeriod(DAY_3, DAY_5);
        assertThat(first.overlaps(second)).isTrue();
        assertThat(second.overlaps(first)).isTrue();
    }

    @Test
    void backToBackStaysDoNotOverlap() {
        StayPeriod first = new StayPeriod(DAY_1, DAY_3);
        StayPeriod second = new StayPeriod(DAY_3, DAY_5);
        assertThat(first.overlaps(second)).isFalse();
    }
}
