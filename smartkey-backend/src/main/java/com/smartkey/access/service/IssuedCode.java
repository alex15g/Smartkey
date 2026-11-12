package com.smartkey.access.service;

import java.util.UUID;

import com.smartkey.access.domain.AccessWindows;

//the plain code exists only here, it is shown once and never stored
public record IssuedCode(UUID reservationId, String arrivalCode, String departureCode, AccessWindows windows) {
}
