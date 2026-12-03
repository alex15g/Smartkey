"""shared steps of the board tests, on sample logs"""

from pathlib import Path

import pytest

from hil_tools.box_flow import assert_no_pulse, fsm_state
from hil_tools.serial_log import LogBuffer, parse_line
from hil_tools.waiting import HilTimeout

SAMPLES = Path(__file__).parent.parent / "samples"


class FakeBoard:
    def __init__(self, *names):
        self.log = LogBuffer()
        for name in names:
            for raw in (SAMPLES / name).read_bytes().splitlines():
                self.log.append(raw)


def lines(*texts):
    return [parse_line(text, i) for i, text in enumerate(texts)]


def test_fsm_state_is_unknown_without_a_boot_or_a_change():
    assert fsm_state(lines("I (1) net: mode DEGRADED -> ONLINE")) is None


def test_fsm_state_is_locked_after_a_boot():
    assert fsm_state(FakeBoard("boot_online.log").log.lines()) == "LOCKED"


def test_fsm_state_follows_the_last_change():
    assert fsm_state(lines("I (1) app: state LOCKED -> UNLOCKING",
                           "I (2) app: state UNLOCKING -> WAITING_DOOR_OPEN")) == "WAITING_DOOR_OPEN"
    assert fsm_state(FakeBoard("unlock_cycle.log").log.lines()) == "LOCKED"


def test_a_boot_resets_the_state_to_locked():
    assert fsm_state(lines("I (1) app: state LOCKED -> LOCKOUT",
                           "I (430) app: smartkey firmware 0.2.0 started, state LOCKED, mode DEGRADED")) == "LOCKED"


def test_no_pulse_passes_without_unlocking():
    board = FakeBoard("boot_online.log")
    assert_no_pulse(board, 0, sleep=lambda _: None)


def test_no_pulse_fails_on_a_pulse_after_the_mark_only():
    board = FakeBoard("unlock_cycle.log")
    with pytest.raises(HilTimeout, match="the lock pulsed"):
        assert_no_pulse(board, 0, sleep=lambda _: None)
    assert_no_pulse(board, board.log.mark(), sleep=lambda _: None)
