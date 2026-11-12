package com.smartkey.device.service;

import java.util.List;

import com.smartkey.device.domain.KeyBox;
import com.smartkey.device.domain.Slot;

public record KeyBoxView(KeyBox box, List<Slot> slots) {
}
