package com.smartkey.reservation.service;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import com.smartkey.reservation.domain.ReservationStatus;

//what other modules are allowed to ask from the reservation module
public interface ReservationGateway {

    //throws not found when the reservation belongs to another owner
    ReservationView viewForOwner(UUID reservationId, UUID ownerId);

    UUID cabinIdForOwner(UUID reservationId, UUID ownerId);

    ReservationView viewForOwnerForUpdate(UUID reservationId, UUID ownerId);

    //locks a reservation for an internal workflow after the cabin has been locked
    ReservationView viewForMessagingForUpdate(UUID reservationId);

    UUID cabinId(UUID reservationId);

    //locks the reservation while reading its status for physical access
    ReservationStatus statusForAccess(UUID reservationId);

    //locks the reservation candidate before the slot is locked
    Optional<UUID> lockCheckInCandidate(UUID cabinId, Instant at);

    //locks the reservation candidate before the slot is locked
    Optional<UUID> lockCheckOutCandidate(UUID cabinId);

    boolean markCheckedInReservation(UUID reservationId);

    //checkedOutAt is the moment the box reported the key back with the door closed
    boolean markCheckedOutReservation(UUID reservationId, Instant checkedOutAt);
}
