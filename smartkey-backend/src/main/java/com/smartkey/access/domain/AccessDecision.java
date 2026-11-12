package com.smartkey.access.domain;

//phase is set only when access is granted
public record AccessDecision(AccessOutcome outcome, AccessPhase phase) {

    public static AccessDecision granted(AccessPhase phase) {
        return new AccessDecision(AccessOutcome.GRANTED, phase);
    }

    public static AccessDecision denied() {
        return new AccessDecision(AccessOutcome.DENIED, null);
    }

    public static AccessDecision lockedOut() {
        return new AccessDecision(AccessOutcome.LOCKED_OUT, null);
    }
}
