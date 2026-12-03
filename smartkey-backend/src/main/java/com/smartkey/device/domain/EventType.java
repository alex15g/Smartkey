package com.smartkey.device.domain;

//the first group comes from the box, the second one is created by the server
public enum EventType {
    DOOR_OPENED,
    DOOR_CLOSED,
    KEY_REMOVED,
    KEY_RETURNED,
    SCAN_REJECTED,
    SCAN_ACCEPTED,
    TAMPER,
    POWER_LOST,
    POWER_RESTORED,
    BATTERY_LOW,
    MODE_CHANGED,
    OFFLINE_CODE_USED,

    UNAUTHORIZED_DOOR_OPEN,
    DEVICE_ONLINE,
    DEVICE_OFFLINE,
    COMMAND_FAILED,
    ACCESS_LOCKED_OUT,
    KEY_NOT_RETURNED,
    KEY_STATE_CONFLICT,
    UNLOCK_UNCONFIRMED,
    DEVICE_MESSAGE_REJECTED,
    BACKUP_CODE_USED,
    SLOT_STATE_RECONCILED,
    STAFF_CARD_USED,
    STAFF_CARD_REJECTED,
    ARRIVAL_KEY_MISSING,
    DOOR_LEFT_OPEN;

    //events that the owner must hear about
    public boolean isAlert() {
        return switch (this) {
            case TAMPER, POWER_LOST, BATTERY_LOW, UNAUTHORIZED_DOOR_OPEN, DEVICE_OFFLINE, COMMAND_FAILED,
                    ACCESS_LOCKED_OUT, KEY_NOT_RETURNED, KEY_STATE_CONFLICT,
                    UNLOCK_UNCONFIRMED, DEVICE_MESSAGE_REJECTED, BACKUP_CODE_USED, SLOT_STATE_RECONCILED,
                    STAFF_CARD_REJECTED, ARRIVAL_KEY_MISSING, DOOR_LEFT_OPEN -> true;
            default -> false;
        };
    }

    //good news the owner sees in the portal only, without an email
    public boolean isOwnerNotice() {
        return this == POWER_RESTORED;
    }
}
