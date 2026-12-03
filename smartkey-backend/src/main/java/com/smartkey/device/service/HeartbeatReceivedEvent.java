package com.smartkey.device.service;

//a known box sent an online status, published inside the status transaction
public record HeartbeatReceivedEvent(String deviceId) {
}
