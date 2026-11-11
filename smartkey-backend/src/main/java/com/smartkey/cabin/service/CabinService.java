package com.smartkey.cabin.service;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.cabin.domain.Cabin;
import com.smartkey.cabin.domain.CabinRepository;
import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.shared.error.NotFoundException;

@Service
public class CabinService implements CabinGateway {

    private final CabinRepository cabins;
    private final Clock clock;

    public CabinService(CabinRepository cabins, Clock clock) {
        this.cabins = cabins;
        this.clock = clock;
    }

    @Transactional
    public Cabin create(String name, String description, int capacity) {
        return cabins.save(new Cabin(name, description, capacity, clock.instant()));
    }

    @Transactional(readOnly = true)
    public List<Cabin> findAll() {
        return cabins.findAll();
    }

    @Transactional(readOnly = true)
    public Cabin getById(UUID id) {
        return cabins.findById(id).orElseThrow(() -> notFound(id));
    }

    @Transactional
    public Cabin deactivate(UUID id) {
        Cabin cabin = cabins.findById(id).orElseThrow(() -> notFound(id));
        cabin.deactivate();
        return cabin;
    }

    // mandatory: the lock only makes sense inside the caller transaction
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public CabinView requireActiveForBooking(UUID cabinId) {
        Cabin cabin = cabins.findByIdForUpdate(cabinId).orElseThrow(() -> notFound(cabinId));
        if (!cabin.isActive()) {
            throw new BusinessRuleException("cabin is not active");
        }
        return new CabinView(cabin.getId(), cabin.getCapacity());
    }

    private NotFoundException notFound(UUID id) {
        return new NotFoundException("cabin not found: " + id);
    }
}
