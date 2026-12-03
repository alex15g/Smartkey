"""deadlines and timeouts with a fake clock"""

import pytest

from hil_tools import waiting
from hil_tools.waiting import Deadline, HilTimeout, wait_until


class FakeClock:
    def __init__(self):
        self.now = 100.0
        self.sleeps = []

    def __call__(self):
        return self.now

    def sleep(self, seconds):
        self.sleeps.append(seconds)
        self.now += seconds


def test_deadline_counts_down_and_expires():
    clock = FakeClock()
    deadline = Deadline(10, clock)
    assert deadline.remaining() == 10 and not deadline.expired()
    clock.now += 4
    assert deadline.remaining() == 6
    clock.now += 6
    assert deadline.expired() and deadline.remaining() == 0


@pytest.mark.parametrize("seconds", [0, -1])
def test_deadline_needs_a_positive_time(seconds):
    with pytest.raises(ValueError):
        Deadline(seconds)


def test_wait_until_returns_the_first_truthy_value():
    clock = FakeClock()
    answers = iter([None, 0, "", "found"])
    assert wait_until(lambda: next(answers), 10, "x", interval=1, clock=clock, sleep=clock.sleep) == "found"
    assert clock.sleeps == [1, 1, 1]


def test_wait_until_stops_at_the_limit_with_a_clear_message():
    clock = FakeClock()
    with pytest.raises(HilTimeout) as failure:
        wait_until(lambda: None, 5, "the ack", interval=2, clock=clock, sleep=clock.sleep,
                   detail=lambda: "last ack none")
    assert str(failure.value) == "the ack did not happen within 5 s; last ack none"
    #never sleeps past the deadline
    assert sum(clock.sleeps) <= 5 + 0.01


def test_wait_until_checks_once_more_at_the_deadline():
    clock = FakeClock()
    calls = []

    def check():
        calls.append(clock.now)
        return clock.now >= 105

    assert wait_until(check, 5, "x", interval=10, clock=clock, sleep=clock.sleep)
    assert calls == [100.0, 105.0]


def test_a_timeout_is_an_assertion_so_pytest_reports_a_failure():
    assert issubclass(HilTimeout, AssertionError)


def test_timeouts_follow_the_firmware_numbers():
    assert waiting.heartbeat_timeout() == 40
    assert waiting.heartbeat_timeout(3, margin_s=5) == 95
    assert waiting.reconnect_timeout() == 60
    assert waiting.link_loss_timeout() == 55
    assert waiting.unlock_cycle_timeout() == 21
    with pytest.raises(ValueError):
        waiting.heartbeat_timeout(0)


def test_gaps_outside_the_tolerance():
    times = [0, 30, 61, 90, 128]
    assert waiting.gaps(times) == [30, 31, 29, 38]
    assert waiting.gaps_outside(times, 30, 5) == [38]
    assert waiting.gaps_outside([5], 30, 5) == []
