package com.smartkey.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.smartkey.access.domain.AccessWindows;
import com.smartkey.shared.error.BusinessRuleException;

class AccessWindowsTest {

    private static final Duration TWO_HOURS = Duration.ofHours(2);

    private final AccessWindows windows = AccessWindows.forStay(
            Instant.parse("2026-12-07T14:00:00Z"), Instant.parse("2026-12-09T11:00:00Z"), TWO_HOURS, TWO_HOURS);

    @Test
    void arrivalWindowKeepsItsExistingCutoffAndDepartureStartsAtCheckIn() {
        assertThat(windows.arrivalFrom()).isEqualTo(Instant.parse("2026-12-07T14:00:00Z"));
        assertThat(windows.arrivalUntil()).isEqualTo(Instant.parse("2026-12-09T09:00:00Z"));
        assertThat(windows.departureFrom()).isEqualTo(windows.arrivalFrom());
        assertThat(windows.departureUntil()).isEqualTo(Instant.parse("2026-12-09T13:00:00Z"));
    }

    @Test
    void earlyCheckInMovesOnlyTheStartAndLateCheckOutMovesBothEnds() {
        AccessWindows early = AccessWindows.forStay(Instant.parse("2026-12-07T10:00:00Z"),
                Instant.parse("2026-12-09T11:00:00Z"), TWO_HOURS, TWO_HOURS);
        AccessWindows late = AccessWindows.forStay(Instant.parse("2026-12-07T14:00:00Z"),
                Instant.parse("2026-12-09T14:00:00Z"), TWO_HOURS, TWO_HOURS);

        assertThat(early.arrivalFrom()).isEqualTo(Instant.parse("2026-12-07T10:00:00Z"));
        assertThat(early.departureFrom()).isEqualTo(early.arrivalFrom());
        assertThat(early.departureUntil()).isEqualTo(windows.departureUntil());
        assertThat(late.arrivalFrom()).isEqualTo(windows.arrivalFrom());
        assertThat(late.arrivalUntil()).isEqualTo(Instant.parse("2026-12-09T12:00:00Z"));
        assertThat(late.departureUntil()).isEqualTo(Instant.parse("2026-12-09T16:00:00Z"));
    }

    @Test
    void overlappingWindowsAreValidBecauseThePinHmacSelectsThePhase() {
        assertThat(windows.arrivalUntil()).isAfter(windows.departureFrom());
    }

    @Test
    void eachWindowMustRemainIndividuallyValid() {
        Instant start = Instant.parse("2026-12-07T10:00:00Z");

        assertThatThrownBy(() -> new AccessWindows(start, start,
                start, start.plusSeconds(7200))).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> new AccessWindows(start, start.plusSeconds(3600),
                start.minusSeconds(1), start.plusSeconds(7200))).isInstanceOf(BusinessRuleException.class);
    }
}
