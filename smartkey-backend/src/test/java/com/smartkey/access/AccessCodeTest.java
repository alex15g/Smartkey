package com.smartkey.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.smartkey.access.domain.AccessCode;
import com.smartkey.access.domain.AccessPhase;
import com.smartkey.access.domain.AccessWindows;

class AccessCodeTest {

    private static final Instant CHECK_IN = Instant.parse("2026-12-07T14:00:00Z");
    private static final Instant CHECK_OUT = Instant.parse("2026-12-09T11:00:00Z");
    private static final AccessWindows WINDOWS = AccessWindows.forStay(CHECK_IN, CHECK_OUT,
            Duration.ofHours(2), Duration.ofHours(2));

    @Test
    void hmacMatchIdentifiesThePhaseEvenWhileWindowsOverlap() {
        AccessCode code = code("arrival-hmac", "departure-hmac");
        Clock clock = Clock.fixed(Instant.parse("2026-12-08T12:00:00Z"), ZoneOffset.UTC);

        assertThat(code.phaseForHmac("arrival-hmac")).contains(AccessPhase.ARRIVAL);
        assertThat(code.phaseForHmac("departure-hmac")).contains(AccessPhase.DEPARTURE);
        assertThat(code.phaseForHmac("unknown-hmac")).isEmpty();
        assertThat(code.isUsable(AccessPhase.ARRIVAL, clock.instant())).isTrue();
        assertThat(code.isUsable(AccessPhase.DEPARTURE, clock.instant())).isTrue();
    }

    @Test
    void ambiguousHmacFailsClosed() {
        AccessCode code = code("same-hmac", "same-hmac");

        assertThat(code.phaseForHmac("same-hmac")).isEmpty();
    }

    @Test
    void consumingDepartureDoesNotConsumeArrivalAndCannotBeRepeated() {
        AccessCode code = code("arrival-hmac", "departure-hmac");
        Clock clock = Clock.fixed(Instant.parse("2026-12-08T12:00:00Z"), ZoneOffset.UTC);

        assertThat(code.consume(AccessPhase.DEPARTURE, clock.instant())).isEqualTo(AccessPhase.DEPARTURE);
        assertThat(code.isUsable(AccessPhase.DEPARTURE, clock.instant())).isFalse();
        assertThat(code.isUsable(AccessPhase.ARRIVAL, clock.instant())).isTrue();
        assertThatThrownBy(() -> code.consume(AccessPhase.DEPARTURE, clock.instant()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void departureIsInvalidAtItsExclusiveExpiryBoundary() {
        AccessCode code = code("arrival-hmac", "departure-hmac");
        Clock clock = Clock.fixed(WINDOWS.departureUntil(), ZoneOffset.UTC);

        assertThat(code.isUsable(AccessPhase.DEPARTURE, clock.instant())).isFalse();
    }

    @Test
    void adjustedWindowsKeepTheCodesAndMoveTheValidityEdges() {
        AccessCode code = code("arrival-hmac", "departure-hmac");
        Instant earlyStart = CHECK_IN.minus(Duration.ofHours(4));
        Instant oldEnd = WINDOWS.departureUntil();

        assertThat(code.isUsable(AccessPhase.ARRIVAL, earlyStart)).isFalse();
        assertThat(code.isUsable(AccessPhase.DEPARTURE, oldEnd)).isFalse();

        code.adjustWindows(AccessWindows.forStay(earlyStart, CHECK_OUT.plus(Duration.ofHours(3)),
                Duration.ofHours(2), Duration.ofHours(2)));

        assertThat(code.getArrivalCodeHmac()).isEqualTo("arrival-hmac");
        assertThat(code.getDepartureCodeHmac()).isEqualTo("departure-hmac");
        assertThat(code.isUsable(AccessPhase.ARRIVAL, earlyStart)).isTrue();
        assertThat(code.isUsable(AccessPhase.ARRIVAL, earlyStart.minusSeconds(1))).isFalse();
        assertThat(code.isUsable(AccessPhase.DEPARTURE, oldEnd)).isTrue();
        assertThat(code.isUsable(AccessPhase.DEPARTURE, code.windows().departureUntil())).isFalse();
    }

    private AccessCode code(String arrivalHmac, String departureHmac) {
        return new AccessCode(UUID.randomUUID(), UUID.randomUUID(), arrivalHmac, departureHmac, WINDOWS, CHECK_IN);
    }
}
