package com.smartkey.device.service;

import com.smartkey.device.domain.OfflineCode;
import com.smartkey.device.domain.OfflineCodeStatus;

//what the owner sees about a code, synced tells if the box confirmed a list that contains it
public record BackupCodeView(OfflineCode code, OfflineCodeStatus status, boolean synced) {
}
