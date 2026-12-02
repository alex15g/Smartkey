package com.smartkey.device.domain;

//what made the compartment open, only some causes can start a stay
public enum OpeningKind {
    ARRIVAL_PIN,
    DEPARTURE_PIN,
    OWNER,
    STAFF_CARD,
    OFFLINE_CODE;

    //a staff card or a departure pin opening never checks a guest in
    public boolean canCheckIn() {
        return this == ARRIVAL_PIN || this == OWNER || this == OFFLINE_CODE;
    }
}
