package com.smartkey.device.service;

import java.time.Clock;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.access.domain.AccessDecision;
import com.smartkey.access.domain.AccessOutcome;
import com.smartkey.access.service.AccessGateway;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyBox;
import com.smartkey.device.domain.KeyBoxRepository;
import com.smartkey.device.domain.Slot;
import com.smartkey.device.domain.SlotRepository;
import com.smartkey.device.protocol.ScanMessage;
import com.smartkey.security.ratelimit.RateLimitProperties;
import com.smartkey.security.ratelimit.RateLimitService;
import com.smartkey.security.ratelimit.TooManyRequestsException;

//a scan becomes an unlock or a deny command, saved in the same transaction as the code consumption
//if the transaction fails the code stays valid and no command exists
@Service
public class ScanService {

    private static final Logger log = LoggerFactory.getLogger(ScanService.class);

    private final MessageDeduplicator deduplicator;
    private final KeyBoxRepository boxes;
    private final SlotRepository slots;
    private final AccessGateway access;
    private final CommandService commands;
    private final DeviceEventRecorder recorder;
    private final Clock clock;
    private final RateLimitService rateLimits;
    private final RateLimitProperties rateLimitProperties;

    public ScanService(MessageDeduplicator deduplicator, KeyBoxRepository boxes, SlotRepository slots,
                       AccessGateway access, CommandService commands, DeviceEventRecorder recorder, Clock clock,
                       RateLimitService rateLimits, RateLimitProperties rateLimitProperties) {
        this.deduplicator = deduplicator;
        this.boxes = boxes;
        this.slots = slots;
        this.access = access;
        this.commands = commands;
        this.recorder = recorder;
        this.clock = clock;
        this.rateLimits = rateLimits;
        this.rateLimitProperties = rateLimitProperties;
    }

    @Transactional
    public void handle(String deviceId, ScanMessage scan) {
        if (!deduplicator.firstTime(scan.messageId())) {
            log.debug("duplicate scan {} ignored", scan.messageId());
            return;
        }
        Optional<KeyBox> found = boxes.findByDeviceId(deviceId);
        if (found.isEmpty()) {
            log.warn("scan from unknown device {}", deviceId);
            return;
        }
        KeyBox box = found.get();
        box.touch(clock.instant());

        Optional<Slot> slot = slots.findByKeyBoxIdAndSlotNumber(box.getId(), scan.slot());
        if (slot.isEmpty()) {
            recorder.record(box, scan.slot(), EventType.SCAN_REJECTED, scan.scannedAt(), "unknown slot");
            commands.enqueueDeny(box, scan.slot(), AccessOutcome.DENIED.name());
            return;
        }
        try {
            rateLimits.check("access-device", deviceId,
                    rateLimitProperties.accessPerDevice(), rateLimitProperties.window());
            rateLimits.check("access-cabin", slot.get().getCabinId().toString(),
                    rateLimitProperties.accessPerCabin(), rateLimitProperties.window());
        } catch (TooManyRequestsException ex) {
            recorder.record(box, slot.get().getSlotNumber(), EventType.ACCESS_LOCKED_OUT,
                    scan.scannedAt(), "access rate limit exceeded");
            commands.enqueueDeny(box, slot.get().getSlotNumber(), "LOCKED_OUT");
            return;
        }
        decide(box, slot.get(), scan);
    }

    private void decide(KeyBox box, Slot slot, ScanMessage scan) {
        AccessDecision decision = access.verify(slot.getCabinId(), scan.code());
        if (decision.outcome() == AccessOutcome.GRANTED) {
            recorder.record(box, slot.getSlotNumber(), EventType.SCAN_ACCEPTED, scan.scannedAt(), null);
            commands.enqueueUnlock(box, slot.getSlotNumber(), decision.phase(), decision.codeId());
            return;
        }
        recorder.record(box, slot.getSlotNumber(), EventType.SCAN_REJECTED, scan.scannedAt(), decision.outcome().name());
        if (decision.outcome() == AccessOutcome.LOCKED_OUT) {
            recorder.record(box, slot.getSlotNumber(), EventType.ACCESS_LOCKED_OUT, scan.scannedAt(),
                    "access temporarily locked after repeated invalid attempts");
        }
        commands.enqueueDeny(box, slot.getSlotNumber(), decision.outcome().name());
    }
}
