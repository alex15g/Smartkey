package com.smartkey.access.domain;

import java.util.UUID;

//phase and code id are set only when access is granted
public record AccessDecision(AccessOutcome outcome, AccessPhase phase, UUID codeId) {

    public static AccessDecision granted(AccessPhase phase, UUID codeId) {
        return new AccessDecision(AccessOutcome.GRANTED, phase, codeId);
    }

    public static AccessDecision denied() {
        return new AccessDecision(AccessOutcome.DENIED, null, null);
    }

    public static AccessDecision lockedOut() {
        return new AccessDecision(AccessOutcome.LOCKED_OUT, null, null);
    }
}
