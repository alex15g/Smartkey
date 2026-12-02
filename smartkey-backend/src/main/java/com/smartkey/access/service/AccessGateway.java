package com.smartkey.access.service;

import java.util.UUID;

import com.smartkey.access.domain.AccessDecision;
import com.smartkey.access.domain.AccessPhase;
import com.smartkey.access.domain.StaffCardDecision;

//what other modules are allowed to ask from the access module
public interface AccessGateway {

    //checks the code, consumes it when it is good and writes the attempt, all in the caller transaction
    AccessDecision verify(UUID cabinId, String code);

    //decides a tap of a staff rfid card for the cabin of the slot, nothing is consumed, in the caller transaction
    StaffCardDecision verifyCard(UUID cabinId, String uid);

    //true while the cabin refuses every code because of repeated wrong ones
    boolean isLockedOut(UUID cabinId);

    //gives back one consumed phase when the box proved that it did not unlock, in the caller transaction
    boolean restoreAfterUnlockNotPerformed(UUID accessCodeId, AccessPhase phase);
}
