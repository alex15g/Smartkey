package com.smartkey.device.service;

import com.smartkey.device.domain.OfflineCode;

//the pin exists only here, it is shown to the owner once and never stored
public record CreatedBackupCode(OfflineCode code, String pin) {
}
