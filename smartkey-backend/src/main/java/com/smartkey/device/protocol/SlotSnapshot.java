package com.smartkey.device.protocol;

//sensor state of one compartment sent with the status at connect, null means the sensor is not reported
public record SlotSnapshot(Integer slot, Boolean doorOpen, Boolean keyPresent) {
}
