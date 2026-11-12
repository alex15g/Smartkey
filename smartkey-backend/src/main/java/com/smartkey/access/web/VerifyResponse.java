package com.smartkey.access.web;

import com.smartkey.access.domain.AccessDecision;
import com.smartkey.access.domain.AccessOutcome;
import com.smartkey.access.domain.AccessPhase;

//phase tells the box what to expect next: key removed at arrival, key returned at departure
public record VerifyResponse(AccessOutcome outcome, AccessPhase phase) {

    public static VerifyResponse from(AccessDecision decision) {
        return new VerifyResponse(decision.outcome(), decision.phase());
    }
}
