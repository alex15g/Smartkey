"""the box loses the broker and comes back; the link is cut in the test relay, never in a container

wi-fi stays up during these tests, so a box that had its time from sntp keeps it
"""

from datetime import timedelta

import pytest

from hil_tools import serial_log
from hil_tools.backend_api import ApiError
from hil_tools.box_flow import utc_now, wait_boot, wait_ready
from hil_tools.waiting import link_loss_timeout, reconnect_timeout, wait_until

pytestmark = pytest.mark.hil_auto

#the box clock has a resolution of one second and may differ a little from the pc
TIME_TOLERANCE = timedelta(seconds=10)
#the broker publishes the last will as soon as the tcp link of the box is reset
LAST_WILL_S = 10


def _cut_and_wait_degraded(proxy, board):
    log_mark = board.log.mark()
    cut_at = utc_now()
    proxy.cut()
    board.log.wait_for(r"^mode ONLINE -> DEGRADED$", link_loss_timeout(), since=log_mark, tag="net",
                       what="mode DEGRADED after the cut")
    return cut_at


def _mode_event(detail):
    return lambda event: event.type == "MODE_CHANGED" and event.detail == detail


def test_lost_link_goes_degraded_and_comes_back_in_order(online_box, proxy, board, mqtt, api, hil_config):
    mqtt_mark = mqtt.buffer.mark()
    log_mark = board.log.mark()
    cut_at = _cut_and_wait_degraded(proxy, board)

    mqtt.buffer.wait_for("status", lambda status: not status.online, timeout=LAST_WILL_S, since=mqtt_mark,
                         what="the last will {online: false}")
    wait_until(lambda: not api.box(online_box["id"])["online"], 30, "the backend marking the box offline")
    with pytest.raises(ApiError) as refused:
        api.remote_unlock(online_box["id"], hil_config.slot, "hil test: unlock while the box is offline")
    assert refused.value.status == 409, "the backend must refuse an owner unlock for an offline box"
    board.log.assert_absent(r"^state ", since=log_mark, tag="app", what="the fsm moved while degraded")

    restored_at = utc_now()
    proxy.restore()
    board.log.wait_for(r"^mode DEGRADED -> ONLINE$", reconnect_timeout(), since=log_mark, tag="net",
                       what="mode ONLINE after the link came back")
    online = mqtt.buffer.wait_for("events", _mode_event("ONLINE"), timeout=30, since=mqtt_mark,
                                  what="MODE_CHANGED ONLINE")
    degraded = mqtt.buffer.find("events", _mode_event("DEGRADED"), since=mqtt_mark)
    assert degraded is not None, "MODE_CHANGED DEGRADED was not sent after the reconnect"
    assert degraded.index < online.index, "DEGRADED must be sent before ONLINE"
    assert degraded.value.late is True and degraded.value.previous_mode == "ONLINE"
    assert online.value.late is False and online.value.previous_mode == "DEGRADED"
    assert cut_at - TIME_TOLERANCE <= degraded.value.occurred_at <= restored_at + TIME_TOLERANCE, (
        "occurredAt of DEGRADED is not the moment of the cut")

    snapshot = mqtt.buffer.wait_for("status", lambda status: status.online and status.slots is not None,
                                    timeout=30, since=online.index, what="the snapshot after the reconnect")
    assert snapshot.value.mode == "ONLINE"
    wait_ready(api, online_box["id"], 30)
    stored = [event for event in api.events(online_box["id"], 20) if event["type"] == "MODE_CHANGED"
              and event["detail"] == "DEGRADED" and event["late"] and event["previousMode"] == "ONLINE"]
    assert stored, "the backend did not store the late MODE_CHANGED DEGRADED"


def test_offline_journal_survives_a_reboot(online_box, proxy, board, mqtt, api):
    mqtt_mark = mqtt.buffer.mark()
    cut_at = _cut_and_wait_degraded(proxy, board)

    mark = board.reboot()
    wait_boot(board, mark)
    journal = board.log.wait_for(serial_log.JOURNAL_AT_BOOT, 10, since=mark, tag="journal",
                                 what="the journal line at boot")
    waiting = int(serial_log.matches(journal, serial_log.JOURNAL_AT_BOOT).group(1))
    assert waiting >= 1, "the MODE_CHANGED DEGRADED of the previous boot was lost"
    summary = serial_log.boot_summary(board.log.lines(mark))
    assert summary["dropped_at_boot"] == 0, "events with a time must survive a reboot"

    proxy.restore()
    board.log.wait_for(r"^mode DEGRADED -> ONLINE$", reconnect_timeout() + 30, since=mark, tag="net",
                       what="mode ONLINE after the reboot")
    degraded = mqtt.buffer.wait_for("events", _mode_event("DEGRADED"), timeout=30, since=mqtt_mark,
                                    what="the saved MODE_CHANGED DEGRADED").value
    assert degraded.late is True
    assert abs(degraded.occurred_at - cut_at) <= TIME_TOLERANCE, "occurredAt is not the moment before the reboot"
    mqtt.buffer.wait_for("events", _mode_event("ONLINE"), timeout=30, since=mqtt_mark, what="MODE_CHANGED ONLINE")
