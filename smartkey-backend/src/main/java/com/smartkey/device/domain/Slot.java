package com.smartkey.device.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

//one compartment of a box, it holds the key of exactly one cabin
@Entity
@Table(name = "slots")
public class Slot {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "key_box_id", nullable = false, updatable = false)
    private UUID keyBoxId;

    @Column(name = "slot_number", nullable = false, updatable = false)
    private int slotNumber;

    @Column(name = "cabin_id", nullable = false, updatable = false)
    private UUID cabinId;

    @Enumerated(EnumType.STRING)
    @Column(name = "key_state", nullable = false, length = 20)
    private KeyState keyState;

    @Enumerated(EnumType.STRING)
    @Column(name = "door_state", nullable = false, length = 20)
    private DoorState doorState;

    protected Slot() {
        //for jpa
    }

    public Slot(UUID keyBoxId, int slotNumber, UUID cabinId) {
        this.keyBoxId = keyBoxId;
        this.slotNumber = slotNumber;
        this.cabinId = cabinId;
        this.keyState = KeyState.UNKNOWN;
        this.doorState = DoorState.UNKNOWN;
    }

    public void keyRemoved() {
        this.keyState = KeyState.WITH_GUEST;
    }

    public void keyReturned() {
        this.keyState = KeyState.IN_BOX;
    }

    public void doorOpened() {
        this.doorState = DoorState.OPEN;
    }

    public void doorClosed() {
        this.doorState = DoorState.CLOSED;
    }

    //sensor values reported by the box at connect, they win over the stored state
    public void reconcileDoor(DoorState reported) {
        this.doorState = reported;
    }

    public void reconcileKey(KeyState reported) {
        this.keyState = reported;
    }

    public UUID getId() {
        return id;
    }

    public UUID getKeyBoxId() {
        return keyBoxId;
    }

    public int getSlotNumber() {
        return slotNumber;
    }

    public UUID getCabinId() {
        return cabinId;
    }

    public KeyState getKeyState() {
        return keyState;
    }

    public DoorState getDoorState() {
        return doorState;
    }
}
