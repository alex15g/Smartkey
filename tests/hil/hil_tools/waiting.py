"""waiting with a clear limit and the timeouts derived from the firmware and the contract"""

import time

#from the contract and the firmware (docs/mqtt-protocol.md, docs/firmware/FIRMWARE.md)
HEARTBEAT_S = 30
#esp-mqtt waits 10 s before a new connection, the backend answers the status at once
MQTT_RECONNECT_S = 10
#a lost tcp link is seen at once, a silent one after 1.5 keepalives of 30 s
KEEPALIVE_S = 30
#the fsm waits 15 s for the door after the 1 s pulse
DOOR_OPEN_TIMEOUT_S = 15
LOCK_PULSE_S = 1
#backend retries of a command: 15 s ack timeout, five sends
COMMAND_ACK_S = 15
#boot of the esp32 up to the first log of the app, plus the pbkdf2 calibration
BOOT_S = 20
#wifi, sntp (lwip waits up to 5 s, retries after tens of seconds) and mqtt after a boot
ONLINE_AFTER_BOOT_S = 90
#5 refused codes lock the keypad for 5 minutes, in the box and in the backend
LOCKOUT_S = 300
MAX_DENIALS = 5
#a code checked on the box offline may take up to 60 s before the fsm gives up
OFFLINE_CHECK_S = 60
#open door limit of the test stack (SMARTKEY_DOOR_OPEN_LIMIT in stack/docker-compose.hil.yml) and its job period
DOOR_LEFT_OPEN_S = 60
DOOR_WATCHDOG_S = 30
#events kept by the offline journal of the box (EVENT_OUTBOX_SIZE)
JOURNAL_CAPACITY = 32


class HilTimeout(AssertionError):
    """a waited condition did not happen; an assertion, so pytest shows it as a test failure"""


class Deadline:
    def __init__(self, seconds, clock=time.monotonic):
        if seconds <= 0:
            raise ValueError("a deadline needs a positive number of seconds")
        self._clock = clock
        self.seconds = seconds
        self._end = clock() + seconds

    def remaining(self):
        return max(0.0, self._end - self._clock())

    def expired(self):
        return self._clock() >= self._end


def wait_until(check, timeout, what, interval=0.5, clock=time.monotonic, sleep=time.sleep, detail=None):
    """calls check until it returns something truthy and returns that value

    detail is a function that explains the last state in the error message
    """
    deadline = Deadline(timeout, clock)
    while True:
        value = check()
        if value:
            return value
        if deadline.expired():
            extra = ""
            if detail is not None:
                extra = "; " + detail()
            raise HilTimeout(f"{what} did not happen within {timeout:g} s{extra}")
        sleep(min(interval, max(deadline.remaining(), 0.01)))


def heartbeat_timeout(count=1, margin_s=10):
    """time to wait for count heartbeats"""
    if count < 1:
        raise ValueError("count must be at least 1")
    return count * HEARTBEAT_S + margin_s


def reconnect_timeout(margin_s=20):
    """time from a restored broker link to the box being online again"""
    return MQTT_RECONNECT_S + KEEPALIVE_S + margin_s


def link_loss_timeout(margin_s=10):
    """time from a cut link to the box noticing it, the slow case is a silent link"""
    return int(KEEPALIVE_S * 1.5) + margin_s


def unlock_cycle_timeout(margin_s=5):
    """time from an unlock ack to the fsm being locked again without a door event"""
    return LOCK_PULSE_S + DOOR_OPEN_TIMEOUT_S + margin_s


def gaps(times):
    """differences between consecutive times"""
    return [later - earlier for earlier, later in zip(times, times[1:])]


def gaps_outside(times, expected, tolerance):
    """the gaps that differ from expected by more than tolerance"""
    return [gap for gap in gaps(times) if abs(gap - expected) > tolerance]
