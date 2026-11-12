package com.smartkey.access.service;

import java.util.UUID;

public interface CanonicalDeviceIdentityProvider {

    String requireDeviceIdForCabin(UUID cabinId);
}
