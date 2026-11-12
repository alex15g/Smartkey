package com.smartkey.cabin.service;

import java.util.UUID;

// what other modules are allowed to ask from the cabin module
public interface CabinGateway {

    // locks the cabin row until the caller transaction ends
    CabinView requireActiveForBooking(UUID cabinId);

    // Owner-portal booking must validate ownership while locking the same cabin row.
    CabinView requireActiveForBooking(UUID cabinId, UUID ownerId);

    //throws not found when the cabin does not exist or belongs to someone else
    void requireOwnedBy(UUID cabinId, UUID ownerId);

    //locks the cabin row for the caller transaction, used to serialize access scans
    void lockActive(UUID cabinId);

    //locks an existing cabin row without requiring it to be active
    void lockForUpdate(UUID cabinId);
}
