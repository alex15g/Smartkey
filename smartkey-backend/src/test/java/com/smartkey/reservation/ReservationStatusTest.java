package com.smartkey.reservation;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.smartkey.reservation.domain.ReservationStatus;

class ReservationStatusTest {

    @Test
    void pendingCanBeConfirmedOrCancelled() {
        assertThat(ReservationStatus.PENDING.canMoveTo(ReservationStatus.CONFIRMED)).isTrue();
        assertThat(ReservationStatus.PENDING.canMoveTo(ReservationStatus.CANCELLED)).isTrue();
        assertThat(ReservationStatus.PENDING.canMoveTo(ReservationStatus.CHECKED_IN)).isFalse();
    }

    @Test
    void finalStatesAllowNothing() {
        for (ReservationStatus next : ReservationStatus.values()) {
            assertThat(ReservationStatus.CANCELLED.canMoveTo(next)).isFalse();
            assertThat(ReservationStatus.CHECKED_OUT.canMoveTo(next)).isFalse();
        }
    }

    //r19: only a confirmed stay can become a no-show and nothing leaves that state
    @Test
    void noShowComesOnlyFromConfirmedAndIsFinal() {
        assertThat(ReservationStatus.CONFIRMED.canMoveTo(ReservationStatus.NO_SHOW)).isTrue();
        for (ReservationStatus status : ReservationStatus.values()) {
            if (status != ReservationStatus.CONFIRMED) {
                assertThat(status.canMoveTo(ReservationStatus.NO_SHOW)).isFalse();
            }
            assertThat(ReservationStatus.NO_SHOW.canMoveTo(status)).isFalse();
        }
        assertThat(ReservationStatus.NO_SHOW.blocksDates()).isFalse();
    }

    @Test
    void finishedReservationsDoNotBlockDates() {
        assertThat(ReservationStatus.blocking())
                .containsExactlyInAnyOrder(ReservationStatus.PENDING, ReservationStatus.CONFIRMED,
                        ReservationStatus.CHECKED_IN, ReservationStatus.OVERDUE);
    }
}
