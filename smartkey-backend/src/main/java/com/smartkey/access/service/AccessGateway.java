package com.smartkey.access.service;

import java.util.UUID;

import com.smartkey.access.domain.AccessDecision;

//what other modules are allowed to ask from the access module
public interface AccessGateway {

    //checks the code, consumes it when it is good and writes the attempt, all in the caller transaction
    AccessDecision verify(UUID cabinId, String code);
}
