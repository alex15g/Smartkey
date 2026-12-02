package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

import com.smartkey.reservation.domain.ReservationStatus;
import com.smartkey.reservation.service.ReservationProperties;
import com.smartkey.reservation.service.ReservationScheduler;
import com.smartkey.reservation.service.ReservationService;

//a checked-in stay is overdue exactly when its departure pin window ends: start included, end excluded
class OverdueBoundaryIntegrationTest extends DeviceTestSupport {

    @Autowired
    private ReservationService reservationService;

    @Autowired
    private ReservationProperties reservationProperties;

    @Test
    void oneHourFiftyNineMinutesAfterCheckOutTheStayIsStillCheckedIn() throws Exception {
        assertThat(statusAfterTheJobRunsAt(Duration.ofMinutes(119))).isEqualTo(ReservationStatus.CHECKED_IN);
    }

    @Test
    void exactlyTwoHoursAfterCheckOutTheStayIsOverdue() throws Exception {
        assertThat(statusAfterTheJobRunsAt(Duration.ofHours(2))).isEqualTo(ReservationStatus.OVERDUE);
    }

    @Test
    void twoHoursAndOneMinuteAfterCheckOutTheStayIsOverdue() throws Exception {
        assertThat(statusAfterTheJobRunsAt(Duration.ofMinutes(121))).isEqualTo(ReservationStatus.OVERDUE);
    }

    @Test
    void theOverdueLimitAndTheDeparturePinWindowEndComeFromTheSameValue() throws Exception {
        Setup setup = setupStay(Instant.now().minus(1, ChronoUnit.HOURS), Instant.now().plus(3, ChronoUnit.HOURS));
        MvcResult issued = mvc.perform(post("/api/reservations/" + setup.reservationId() + "/access-code")
                        .header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isCreated()).andReturn();
        Instant departureUntil = Instant.parse(readField(issued, "departureUntil"));

        assertThat(reservationProperties.departureGrace()).isEqualTo(Duration.ofHours(2));
        assertThat(departureUntil).isEqualTo(reservationOf(setup).getCheckOutAt().plus(reservationProperties.departureGrace()));
    }

    //a stay that ended three hours ago, checked in, the job runs the given time after its check-out
    private ReservationStatus statusAfterTheJobRunsAt(Duration afterCheckOut) throws Exception {
        Instant checkOut = Instant.now().minus(3, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
        Setup setup = setupStay(checkOut.minus(1, ChronoUnit.DAYS), checkOut);
        assertThat(reservationService.markCheckedIn(UUID.fromString(setup.cabinId()), checkOut.minus(1, ChronoUnit.HOURS)))
                .isTrue();
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);

        Clock jobClock = Clock.fixed(checkOut.plus(afterCheckOut), ZoneOffset.UTC);
        new ReservationScheduler(reservationService, reservationProperties, jobClock).markOverdue();

        return reservationOf(setup).getStatus();
    }
}
