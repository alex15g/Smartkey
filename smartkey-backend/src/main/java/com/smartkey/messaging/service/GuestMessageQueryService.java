package com.smartkey.messaging.service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.smartkey.messaging.domain.GuestMessageRepository;
import com.smartkey.messaging.domain.GuestMessageView;
import com.smartkey.shared.error.ConflictException;
import com.smartkey.shared.error.NotFoundException;

@Service
public class GuestMessageQueryService {

    private final GuestMessageRepository messages;

    public GuestMessageQueryService(GuestMessageRepository messages) {
        this.messages = messages;
    }

    public List<GuestMessageView> list(UUID ownerId, Instant beforeAt, UUID beforeId, int limit) {
        if ((beforeAt == null) != (beforeId == null)) {
            throw new IllegalArgumentException("beforeAt and beforeId must be provided together");
        }
        return messages.findForOwner(ownerId, beforeAt, beforeId, Math.max(1, Math.min(limit, 200)));
    }

    public GuestMessageView get(UUID id, UUID ownerId) {
        return messages.findForOwner(id, ownerId).orElseThrow(() -> new NotFoundException("message not found"));
    }

    public void cancel(UUID id, UUID ownerId) {
        get(id, ownerId);
        if (!messages.cancelForOwner(id, ownerId)) {
            throw new ConflictException("only scheduled or retrying messages can be cancelled");
        }
    }
}
