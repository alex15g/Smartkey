package com.smartkey.access.domain;

import java.util.UUID;

//the card id is set only when the card is accepted
public record StaffCardDecision(AccessOutcome outcome, UUID cardId) {

    public static StaffCardDecision granted(UUID cardId) {
        return new StaffCardDecision(AccessOutcome.GRANTED, cardId);
    }

    public static StaffCardDecision denied() {
        return new StaffCardDecision(AccessOutcome.DENIED, null);
    }
}
