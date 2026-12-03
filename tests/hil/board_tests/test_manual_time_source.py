"""the box takes its time from the backend when sntp cannot answer, on a network without internet

the board is provisioned on that network before pytest starts: the serial port belongs to the test and a test
never sends a wi-fi password; run this module alone (see tests/hil/README.md)
"""

import pytest

from hil_tools import serial_log
from hil_tools.box_flow import utc_now, wait_boot, wait_ready
from hil_tools.person_flow import (DOOR_WINDOW_S, EVENT_TIME_TOLERANCE, assert_moment, do_and_wait,
                                   known_event_ids, owner_unlock, wait_new_event)
from hil_tools.waiting import ONLINE_AFTER_BOOT_S, heartbeat_timeout

pytestmark = pytest.mark.hil_manual

NETWORK_STEPS = (
    "alege o retea fara internet: hotspot de telefon cu datele mobile oprite, sau un router care blocheaza "
    "UDP 123 (NTP) spre internet",
    "conecteaza PC-ul la aceeasi retea si afla IP-ul lui cu ipconfig",
    "INAINTE de pytest: provizioneaza placa pe aceasta retea cu firmware\\tools\\provision.ps1 (SSID-ul retelei, "
    "broker = IP-ul PC-ului, port = HIL_PROXY_PORT)",
    "regula de firewall a proxy-ului trebuie sa acopere si profilul acestei retele (Private sau Public)",
    "dupa test, provizioneaza placa inapoi pe reteaua obisnuita",
)
#the clock of the box after a backend TIME and the pc may differ a little
CLOCK_TOLERANCE_S = 60
BOOT_TO_ONLINE_S = ONLINE_AFTER_BOOT_S + 30


@pytest.fixture
def network_without_internet(operator):
    operator.title("ghid: retea fara internet pentru ora de la backend")
    operator.steps(NETWORK_STEPS)
    if not operator.ask_yes_no("placa si PC-ul sunt acum in reteaua fara internet (pasii 1-4)?"):
        pytest.skip("the network without internet is not ready, see the guide in tests/hil/README.md")


def test_box_uses_backend_time_without_sntp(network_without_internet, manual_box, board, mqtt, api, operator,
                                            hil_config):
    box_id = manual_box["id"]
    reset_at = utc_now()
    mqtt_mark = mqtt.buffer.mark()
    mark = board.reset()
    wait_boot(board, mark)
    board.log.wait_for(r"^mode DEGRADED -> ONLINE$", BOOT_TO_ONLINE_S, since=mark, tag="net",
                       what="mode ONLINE without sntp")
    line = board.log.wait_for(serial_log.CLOCK_SOURCE, 30, since=mark, tag="clock", what="the clock source line")
    assert line.message.startswith("clock source backend"), (
        f"the box logged {line.message!r}: the network still reaches an ntp server")
    board.log.assert_absent(serial_log.BACKEND_TIME_REFUSED, since=mark, tag="clock",
                            what="the box refused the time of the backend")
    wait_ready(api, box_id, 30)

    online = mqtt.buffer.wait_for("events", lambda e: e.type == "MODE_CHANGED" and e.detail == "ONLINE",
                                  timeout=30, since=mqtt_mark, what="MODE_CHANGED ONLINE after the boot").value
    assert reset_at - EVENT_TIME_TOLERANCE <= online.occurred_at <= utc_now() + EVENT_TIME_TOLERANCE, (
        "MODE_CHANGED ONLINE does not carry the moment of this boot")
    status = mqtt.buffer.wait_for("status", lambda s: s.online and s.slots is None, timeout=heartbeat_timeout(),
                                  since=mqtt_mark, what="a heartbeat").value
    drift = abs((status.at - utc_now()).total_seconds())
    assert drift <= CLOCK_TOLERANCE_S, f"the box time differs from the pc by {drift:.0f} s"

    known = known_event_ids(api, box_id)
    operator.wait_enter(f"cutia se va deschide; fii pregatit sa deschizi usa in {DOOR_WINDOW_S} s")
    owner_unlock(api, board, box_id, hil_config.slot, "hil test: door events on the backend clock")
    opened = do_and_wait(operator, board, "deschide usa compartimentului", "DOOR_OPENED", timeout=DOOR_WINDOW_S + 5)
    closed = do_and_wait(operator, board, "inchide usa compartimentului", "DOOR_CLOSED")
    assert_moment(wait_new_event(api, box_id, known, "DOOR_OPENED"), opened)
    assert_moment(wait_new_event(api, box_id, known, "DOOR_CLOSED"), closed)
    operator.say("gata; dupa pytest provizioneaza placa inapoi pe reteaua obisnuita")
