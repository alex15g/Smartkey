"""heartbeat, the box as the backend sees it, and the TIME message"""

from datetime import timedelta

import pytest

from hil_tools import messages
from hil_tools.box_flow import utc_now
from hil_tools.waiting import HEARTBEAT_S, gaps, gaps_outside, heartbeat_timeout, wait_until

pytestmark = pytest.mark.hil_auto

#the box and the backend run on clocks that may differ a little
CLOCK_TOLERANCE_S = 60
#the backend answers a status with TIME right after its transaction
TIME_ANSWER_S = 5


def _heartbeat(status):
    #the periodic status has no snapshot
    return status.online and status.slots is None


def test_heartbeat_comes_every_30_seconds(online_box, mqtt):
    mark = mqtt.buffer.mark()
    wait_until(lambda: len(_heartbeats(mqtt, mark)) >= 3, heartbeat_timeout(3), "three heartbeats")
    times = [item.received_at for item in _heartbeats(mqtt, mark)]
    assert not gaps_outside(times, HEARTBEAT_S, 5), f"heartbeat gaps {[round(g, 1) for g in gaps(times)]} s"


def _heartbeats(mqtt, mark):
    return [item for item in mqtt.buffer.items("status", mark) if not item.retained and _heartbeat(item.value)]


def test_heartbeat_reports_online_mode_and_a_current_time(online_box, mqtt, api):
    mark = mqtt.buffer.mark()
    status = mqtt.buffer.wait_for("status", _heartbeat, timeout=heartbeat_timeout(), since=mark,
                                  what="a heartbeat").value
    assert status.mode == "ONLINE"
    assert status.at is not None, "an ONLINE box always has a time"
    drift = abs((status.at - utc_now()).total_seconds())
    assert drift <= CLOCK_TOLERANCE_S, f"box time differs from the pc by {drift:.0f} s"
    box = api.box(online_box["id"])
    assert box["firmwareVersion"] == status.firmware


def test_backend_sees_the_box_online(online_box, api):
    box = api.box(online_box["id"])
    assert box["online"] is True
    assert box["mode"] == "ONLINE"
    last_seen = messages.parse_iso(box["lastSeenAt"])
    assert utc_now() - last_seen <= timedelta(seconds=3 * HEARTBEAT_S), f"last seen at {box['lastSeenAt']}"


def test_backend_answers_a_heartbeat_with_time(online_box, mqtt):
    mark = mqtt.buffer.mark()
    status = mqtt.buffer.wait_for("status", _heartbeat, timeout=heartbeat_timeout(), since=mark, what="a heartbeat")
    command = mqtt.buffer.wait_for("commands", lambda c: c.type == "TIME", timeout=TIME_ANSWER_S,
                                   since=status.index, what="TIME after the heartbeat").value
    assert messages.is_uuid(command.command_id)
    assert command.epoch_seconds is not None, "TIME without epochSeconds"
    drift = abs(command.epoch_seconds - utc_now().timestamp())
    assert drift <= CLOCK_TOLERANCE_S, f"backend time differs from the pc by {drift:.0f} s"


def test_old_time_is_refused_and_never_acknowledged(online_box, mqtt, board):
    #a time before the firmware build date: a box on the backend clock refuses it, one on sntp ignores it
    command_id, payload = messages.build_command("TIME", epochSeconds=1735689600)
    mark = mqtt.buffer.mark()
    log_mark = board.log.mark()
    mqtt.publish_command(payload)
    status = mqtt.buffer.wait_for("status", _heartbeat, timeout=heartbeat_timeout(), since=mark,
                                  what="a heartbeat after the old TIME").value
    drift = abs((status.at - utc_now()).total_seconds())
    assert drift <= CLOCK_TOLERANCE_S, f"the box took the old time, it differs from the pc by {drift:.0f} s"
    acks = [item for item in mqtt.buffer.items("acks", mark) if item.value.command_id == command_id]
    assert acks == [], "TIME must never be acknowledged"
    assert board.log.find(r"^TIME command", since=log_mark, tag="app") is None, "TIME reached the app task"
