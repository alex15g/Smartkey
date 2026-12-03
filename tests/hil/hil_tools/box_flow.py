"""steps that several hardware tests share: waiting for a boot, for ONLINE, checking that nothing pulsed"""

import time
from datetime import datetime, timezone

from . import serial_log
from .waiting import BOOT_S, ONLINE_AFTER_BOOT_S, wait_until

#the fsm enters UNLOCKING only together with a lock pulse (firmware/components/smartkey_core/src/box_fsm.c)
PULSE = r"-> UNLOCKING$"


def utc_now():
    return datetime.now(timezone.utc)


def backend_says_ready(api, box_id):
    box = api.box(box_id)
    return box if box["online"] and box["mode"] == "ONLINE" else None


def wait_ready(api, box_id, timeout):
    """the backend sees the box online and in ONLINE mode"""
    def detail():
        box = api.box(box_id)
        return f"backend: online={box['online']} mode={box['mode']} lastSeenAt={box['lastSeenAt']}"

    return wait_until(lambda: backend_says_ready(api, box_id), timeout, "the box online in ONLINE mode",
                      interval=2, detail=detail)


def wait_boot(board, mark):
    """the app started after a reset or a reboot; returns the start line"""
    return board.log.wait_for(serial_log.STARTED, BOOT_S, since=mark, tag="app", what="the firmware start line")


def wait_online_after_boot(board, api, box_id, mark):
    board.log.wait_for(r"^mode DEGRADED -> ONLINE$", ONLINE_AFTER_BOOT_S, since=mark, tag="net",
                       what="mode ONLINE after the boot")
    return wait_ready(api, box_id, 30)


def fsm_state(lines):
    """the fsm state after these lines: LOCKED after a boot, then the target of the last change"""
    state = None
    for line in lines:
        if serial_log.matches(line, serial_log.STARTED, "app"):
            state = "LOCKED"
        change = serial_log.matches(line, serial_log.STATE_CHANGE, "app")
        if change:
            state = change.group(2)
    return state


def wait_locked(board, timeout):
    """the fsm is LOCKED, or nothing in this run said otherwise (no boot and no change seen yet)"""
    return wait_until(lambda: fsm_state(board.log.lines()) in (None, "LOCKED"), timeout, "the fsm back in LOCKED",
                      detail=lambda: f"last known state {fsm_state(board.log.lines())}")


def assert_no_pulse(board, mark, settle_s=3, sleep=time.sleep):
    """waits a little, then checks that the fsm never started a lock pulse since the mark"""
    sleep(settle_s)
    board.log.assert_absent(PULSE, since=mark, tag="app", what="the lock pulsed")
