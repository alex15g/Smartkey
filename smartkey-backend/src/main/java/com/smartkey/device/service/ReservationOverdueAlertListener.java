package com.smartkey.device.service;

import java.time.Clock;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyBoxRepository;
import com.smartkey.device.domain.SlotRepository;
import com.smartkey.reservation.service.ReservationOverdueEvent;

@Component
public class ReservationOverdueAlertListener {

    private final SlotRepository slots;
    private final KeyBoxRepository boxes;
    private final DeviceEventRecorder recorder;
    private final Clock clock;

    public ReservationOverdueAlertListener(SlotRepository slots, KeyBoxRepository boxes,
                                           DeviceEventRecorder recorder, Clock clock) {
        this.slots = slots;
        this.boxes = boxes;
        this.recorder = recorder;
        this.clock = clock;
    }

    @EventListener
    public void onReservationOverdue(ReservationOverdueEvent event) {
        slots.findByCabinId(event.cabinId()).ifPresent(slot ->
                boxes.findById(slot.getKeyBoxId()).ifPresent(box ->
                        recorder.record(box, slot.getSlotNumber(), EventType.KEY_NOT_RETURNED,
                                clock.instant(), "reservation exceeded the key return grace period")));
    }
}
