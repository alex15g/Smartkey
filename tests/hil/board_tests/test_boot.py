"""a reset through the dtr/rts lines and what the firmware does until it is online"""

import pytest

from hil_tools import serial_log
from hil_tools.box_flow import wait_boot, wait_online_after_boot, wait_ready
from hil_tools.waiting import ONLINE_AFTER_BOOT_S, reconnect_timeout

pytestmark = pytest.mark.hil_auto

#reasons that mean a crash or a power problem, never expected after a reset by the test
BAD_RESET_REASONS = ("PANIC", "INT_WDT", "TASK_WDT", "WDT", "BROWNOUT")


@pytest.fixture(scope="module")
def fresh_boot(proxy, board, mqtt, api, test_box):
    """one reset for the whole module, the tests below read its log and messages"""
    proxy.restore()
    wait_ready(api, test_box["id"], ONLINE_AFTER_BOOT_S + reconnect_timeout())
    mqtt_mark = mqtt.buffer.mark()
    mark = board.reset()
    wait_boot(board, mark)
    wait_online_after_boot(board, api, test_box["id"], mark)
    lines = board.log.lines(mark)
    return {"mark": mark, "mqtt_mark": mqtt_mark, "lines": lines, "summary": serial_log.boot_summary(lines)}


def test_boot_starts_locked_and_degraded_then_goes_online(fresh_boot):
    summary = fresh_boot["summary"]
    assert summary["firmware"], "no start line"
    assert not summary["config_incomplete"], "the board has no complete configuration, run provision.ps1"
    assert not summary["panics"], f"crash markers in the boot log: {summary['panics'][:3]}"
    assert summary["modes"], "no mode change logged"
    assert summary["modes"][0] == ("DEGRADED", "ONLINE"), f"first mode change was {summary['modes'][0]}"


def test_fsm_stays_locked_during_boot(fresh_boot):
    changes = serial_log.state_changes(fresh_boot["lines"])
    assert changes == [], f"the fsm changed state while nobody used the box: {changes}"


def test_reset_reason_is_logged_and_not_a_crash(fresh_boot):
    reason = fresh_boot["summary"]["reset_reason"]
    assert reason is not None, "no reset reason line"
    assert reason not in BAD_RESET_REASONS, f"reset reason {reason} after a reset by the test"


def test_pbkdf2_calibration_is_within_limit(fresh_boot, hil_config):
    cost = fresh_boot["summary"]["pbkdf2_us_per_1000"]
    assert cost is not None, "no pbkdf2 calibration line from the offline task"
    #about 33 ms per 1000 iterations were measured on the board on 2 december 2026
    assert cost <= hil_config.pbkdf2_max_us, (
        f"pbkdf2 costs {cost} us per 1000 iterations, limit {hil_config.pbkdf2_max_us} "
        f"(about {cost * 120 / 1000:.1f} s per code at 120000 iterations)")


def test_offline_list_and_journal_are_read_at_boot(fresh_boot):
    summary = fresh_boot["summary"]
    assert summary["code_list"] is not None, "the stored offline code list was not reported at boot"
    assert summary["journal_waiting"] is not None, "the offline journal was not reported at boot"
    assert summary["dropped_at_boot"] == 0, f"{summary['dropped_at_boot']} events without a time were dropped"
    errors = [line.text for line in fresh_boot["lines"] if line.tag == "journal" and line.level == "E"]
    assert not errors, f"journal errors at boot: {errors}"


def test_clock_source_is_logged_once(fresh_boot, board, hil_config):
    sources = board.log.find_all(serial_log.CLOCK_SOURCE, since=fresh_boot["mark"], tag="clock")
    assert len(sources) == 1, f"expected one clock source line, found {len(sources)}"
    source = serial_log.matches(sources[0], serial_log.CLOCK_SOURCE).group(1)
    if hil_config.expect_clock:
        assert source == hil_config.expect_clock, f"clock source {source}, expected {hil_config.expect_clock}"


def test_first_status_after_boot_has_the_sensor_snapshot(fresh_boot, mqtt, hil_config):
    def with_snapshot(status):
        return status.online and status.slots is not None

    item = mqtt.buffer.wait_for("status", with_snapshot, timeout=30, since=fresh_boot["mqtt_mark"],
                                what="a status with the sensor snapshot")
    slots = [entry.slot for entry in item.value.slots]
    assert slots == [hil_config.slot], f"snapshot slots {slots}, expected [{hil_config.slot}]"


def test_mode_change_after_boot_is_sent_in_time(fresh_boot, mqtt):
    def online_change(event):
        return event.type == "MODE_CHANGED" and event.detail == "ONLINE"

    event = mqtt.buffer.wait_for("events", online_change, timeout=30, since=fresh_boot["mqtt_mark"],
                                 what="MODE_CHANGED ONLINE after the boot").value
    assert event.previous_mode == "DEGRADED"
    assert event.late is False, "a change to ONLINE is never late"
