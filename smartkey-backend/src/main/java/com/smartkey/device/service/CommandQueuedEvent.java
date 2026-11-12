package com.smartkey.device.service;

//a command was saved, after the commit the dispatcher sends it without waiting for the next poll
public record CommandQueuedEvent() {
}
