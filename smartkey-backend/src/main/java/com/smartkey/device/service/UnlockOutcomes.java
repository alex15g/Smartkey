package com.smartkey.device.service;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.smartkey.access.service.AccessGateway;
import com.smartkey.device.domain.CommandType;
import com.smartkey.device.domain.DeviceCommand;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyBoxRepository;

//what happens to the guest code when an unlock does not end with an ok ack
//definitive failure: the box proved the door stayed locked, the consumed phase is given back
//uncertain failure: the door may have opened, the code stays used and the owner is alerted
@Component
public class UnlockOutcomes {

    private static final Logger log = LoggerFactory.getLogger(UnlockOutcomes.class);

    private final AccessGateway access;
    private final KeyBoxRepository boxes;
    private final DeviceEventRecorder recorder;
    private final Clock clock;

    public UnlockOutcomes(AccessGateway access, KeyBoxRepository boxes, DeviceEventRecorder recorder, Clock clock) {
        this.access = access;
        this.boxes = boxes;
        this.recorder = recorder;
        this.clock = clock;
    }

    //the box answered rejected, it did not unlock
    public void rejected(DeviceCommand command) {
        restore(command);
    }

    //started publish calls decide: none means the box never received the command
    public void expired(DeviceCommand command, int startedPublishCalls) {
        if (command.getType() != CommandType.UNLOCK) {
            return;
        }
        if (startedPublishCalls == 0) {
            restore(command);
            return;
        }
        boxes.findById(command.getKeyBoxId()).ifPresent(box -> recorder.record(box, command.getSlotNumber(),
                EventType.UNLOCK_UNCONFIRMED, clock.instant(), null));
        log.warn("unlock {} expired without an answer, the access code stays used", command.getId());
    }

    private void restore(DeviceCommand command) {
        if (command.getType() != CommandType.UNLOCK || command.getAccessCodeId() == null) {
            return;
        }
        if (access.restoreAfterUnlockNotPerformed(command.getAccessCodeId(), command.getAccessPhase())) {
            log.info("unlock {} was not performed, the access code phase can be used again", command.getId());
        }
    }
}
