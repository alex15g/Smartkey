package com.smartkey.reservation.service;

import java.util.UUID;

//lets the booking flow ask the messaging module for the guest reservation link
public interface GuestLinkGateway {

    //creates the link once and returns the same url on later calls, null when it cannot be issued
    String guestUrlFor(UUID reservationId);
}
