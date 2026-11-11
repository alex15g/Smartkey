package com.smartkey.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.smartkey.cabin.domain.Cabin;
import com.smartkey.cabin.service.CabinService;
import com.smartkey.reservation.domain.Reservation;
import com.smartkey.reservation.domain.ReservationSource;
import com.smartkey.reservation.domain.ReservationStatus;
import com.smartkey.reservation.service.CreateReservationCommand;
import com.smartkey.reservation.service.ReservationService;
import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.shared.error.ConflictException;
import com.smartkey.support.PostgresTestBase;

class ReservationServiceIntegrationTest extends PostgresTestBase {

    private static final Instant D1 = Instant.parse("2026-12-01T14:00:00Z");
    private static final Instant D3 = Instant.parse("2026-12-03T11:00:00Z");
    private static final Instant D5 = Instant.parse("2026-12-05T11:00:00Z");

    @Autowired
    private CabinService cabinService;

    @Autowired
    private ReservationService reservationService;

    @Test
    void createsReservationOnFreeDates() {
        Cabin cabin = cabinService.create("cabin " + UUID.randomUUID(), null, 4);

        Reservation created = reservationService.create(command(cabin.getId(), 2, D1, D3, ReservationSource.MANUAL));

        assertThat(created.getId()).isNotNull();
        assertThat(created.getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
    }

    @Test
    void directRequestStartsAsPending() {
        Cabin cabin = cabinService.create("cabin " + UUID.randomUUID(), null, 4);

        Reservation created = reservationService.create(command(cabin.getId(), 2, D1, D3, ReservationSource.DIRECT));

        assertThat(created.getStatus()).isEqualTo(ReservationStatus.PENDING);
    }

    @Test
    void rejectsOverlappingReservation() {
        Cabin cabin = cabinService.create("cabin " + UUID.randomUUID(), null, 4);
        reservationService.create(command(cabin.getId(), 2, D1, D3, ReservationSource.MANUAL));

        assertThatThrownBy(() -> reservationService.create(command(cabin.getId(), 2, D1, D5, ReservationSource.MANUAL)))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void allowsBackToBackReservations() {
        Cabin cabin = cabinService.create("cabin " + UUID.randomUUID(), null, 4);
        reservationService.create(command(cabin.getId(), 2, D1, D3, ReservationSource.MANUAL));

        Reservation next = reservationService.create(command(cabin.getId(), 2, D3, D5, ReservationSource.MANUAL));

        assertThat(next.getId()).isNotNull();
    }

    @Test
    void cancelledReservationFreesTheDates() {
        Cabin cabin = cabinService.create("cabin " + UUID.randomUUID(), null, 4);
        Reservation first = reservationService.create(command(cabin.getId(), 2, D1, D3, ReservationSource.MANUAL));
        reservationService.cancel(first.getId());

        Reservation second = reservationService.create(command(cabin.getId(), 2, D1, D3, ReservationSource.MANUAL));

        assertThat(second.getId()).isNotNull();
    }

    @Test
    void rejectsTooManyGuests() {
        Cabin cabin = cabinService.create("cabin " + UUID.randomUUID(), null, 2);

        assertThatThrownBy(() -> reservationService.create(command(cabin.getId(), 5, D1, D3, ReservationSource.MANUAL)))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void rejectsInactiveCabin() {
        Cabin cabin = cabinService.create("cabin " + UUID.randomUUID(), null, 4);
        cabinService.deactivate(cabin.getId());

        assertThatThrownBy(() -> reservationService.create(command(cabin.getId(), 2, D1, D3, ReservationSource.MANUAL)))
                .isInstanceOf(BusinessRuleException.class);
    }

    private CreateReservationCommand command(UUID cabinId, int guests, Instant in, Instant out,
                                             ReservationSource source) {
        return new CreateReservationCommand(cabinId, "ion popescu", "ion@example.com", guests, in, out, source);
    }
}
