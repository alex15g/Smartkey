package com.smartkey.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.smartkey.access.domain.AccessPhase;
import com.smartkey.access.domain.AccessWindows;
import com.smartkey.shared.error.BusinessRuleException;

class AccessWindowsTest {

    private static final Duration TWO_HOURS = Duration.ofHours(2);

    //check-in 7 dec 14:00, check-out 9 dec 11:00
    private final AccessWindows windows = AccessWindows.forStay(
            Instant.parse("2026-12-07T14:00:00Z"), Instant.parse("2026-12-09T11:00:00Z"), TWO_HOURS, TWO_HOURS);

    @Test
    void windowsFollowCheckInAndCheckOut() {
        assertThat(windows.arrivalFrom()).isEqualTo(Instant.parse("2026-12-07T14:00:00Z"));
        assertThat(windows.arrivalUntil()).isEqualTo(Instant.parse("2026-12-09T09:00:00Z"));
        assertThat(windows.departureFrom()).isEqualTo(windows.arrivalUntil());
        assertThat(windows.departureUntil()).isEqualTo(Instant.parse("2026-12-09T13:00:00Z"));
    }

    @Test
    void nothingWorksBeforeCheckIn() {
        assertThat(windows.phaseAt(Instant.parse("2026-12-07T13:59:59Z"), false, false)).isEmpty();
    }

    @Test
    void firstUseDuringTheStayIsArrival() {
        assertThat(windows.phaseAt(Instant.parse("2026-12-07T15:00:00Z"), false, false))
                .contains(AccessPhase.ARRIVAL);
    }

    @Test
    void arrivalWorksOnlyOnce() {
        assertThat(windows.phaseAt(Instant.parse("2026-12-08T10:00:00Z"), true, false)).isEmpty();
    }

    @Test
    void departureOpensBeforeCheckOutAndWorksOnce() {
        Instant atDeparture = Instant.parse("2026-12-09T10:00:00Z");

        assertThat(windows.phaseAt(atDeparture, true, false)).contains(AccessPhase.DEPARTURE);
        assertThat(windows.phaseAt(atDeparture, true, true)).isEmpty();
    }

    @Test
    void unusedArrivalDoesNotTurnTheDepartureIntoAnArrival() {
        assertThat(windows.phaseAt(Instant.parse("2026-12-09T10:00:00Z"), false, false))
                .contains(AccessPhase.DEPARTURE);
    }

    @Test
    void nothingWorksAfterTheGracePeriod() {
        assertThat(windows.phaseAt(Instant.parse("2026-12-09T13:00:00Z"), true, false)).isEmpty();
    }

    @Test
    void leadIsCutForVeryShortStays() {
        AccessWindows shortStay = AccessWindows.forStay(
                Instant.parse("2026-12-07T10:00:00Z"), Instant.parse("2026-12-07T12:00:00Z"), TWO_HOURS, TWO_HOURS);

        assertThat(shortStay.arrivalUntil()).isEqualTo(Instant.parse("2026-12-07T11:00:00Z"));
        assertThat(shortStay.departureFrom()).isEqualTo(shortStay.arrivalUntil());
    }

    @Test
    void overlappingWindowsAreRejected() {
        Instant start = Instant.parse("2026-12-07T10:00:00Z");

        assertThatThrownBy(() -> new AccessWindows(start, start.plusSeconds(7200),
                start.plusSeconds(3600), start.plusSeconds(10800)))
                .isInstanceOf(BusinessRuleException.class);
    }
}
