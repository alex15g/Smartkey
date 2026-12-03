"""door and key sensors moved by a person after an owner unlock, and a door left open past the limit

the test stack runs with a door limit of 60 s (SMARTKEY_DOOR_OPEN_LIMIT), production keeps 5 minutes
"""

import time
from datetime import timedelta

import pytest

from hil_tools.box_flow import utc_now
from hil_tools.messages import parse_iso
from hil_tools.person_flow import (DOOR_WINDOW_S, assert_moment, assert_one_click, do_and_wait, known_event_ids,
                                   new_events, occurred_at, owner_unlock, wait_new_event, wait_slot)
from hil_tools.waiting import DOOR_LEFT_OPEN_S, DOOR_WATCHDOG_S, wait_until

pytestmark = pytest.mark.hil_manual

SENSOR_EVENTS = ("DOOR_OPENED", "KEY_REMOVED", "KEY_RETURNED", "DOOR_CLOSED")
#events that would mean the backend took the opening for a forced or impossible one
WRONG_OPENING = {"UNAUTHORIZED_DOOR_OPEN", "KEY_STATE_CONFLICT"}


def test_door_and_key_events_reach_the_backend_with_their_moments(manual_box, api, board, operator, hil_config):
    box_id = manual_box["id"]
    known = known_event_ids(api, box_id)
    operator.wait_enter(f"cutia se va deschide; fii pregatit sa deschizi usa in {DOOR_WINDOW_S} s")
    mark = owner_unlock(api, board, box_id, hil_config.slot, "hil test: door and key events")
    assert_one_click(board, mark)

    seen = {"DOOR_OPENED": do_and_wait(operator, board, "deschide usa compartimentului", "DOOR_OPENED",
                                       timeout=DOOR_WINDOW_S + 5)}
    seen["KEY_REMOVED"] = do_and_wait(operator, board, "scoate cheia din cutie", "KEY_REMOVED")
    seen["KEY_RETURNED"] = do_and_wait(operator, board, "pune cheia la loc", "KEY_RETURNED")
    seen["DOOR_CLOSED"] = do_and_wait(operator, board, "inchide usa compartimentului", "DOOR_CLOSED")

    wait_until(lambda: len(new_events(api, box_id, known, set(SENSOR_EVENTS))) >= len(SENSOR_EVENTS), 30,
               "the four sensor events stored in the backend", interval=2)
    stored = new_events(api, box_id, known, set(SENSOR_EVENTS))
    assert sorted(event["type"] for event in stored) == sorted(SENSOR_EVENTS), "a sensor event was stored twice"
    by_type = {event["type"]: event for event in stored}
    for event in stored:
        assert_moment(event, seen[event["type"]])
    #the box time has a resolution of one second, two quick actions may share it
    moments = [occurred_at(by_type[kind]) for kind in SENSOR_EVENTS]
    assert moments == sorted(moments), "the stored moments are not in the order of the actions"
    wrong = [event["type"] for event in new_events(api, box_id, known, WRONG_OPENING)]
    assert not wrong, f"the backend did not accept the opening: {wrong}"
    wait_slot(api, box_id, hil_config.slot, "CLOSED", "IN_BOX")


def test_door_left_open_alerts_once_per_episode(manual_box, api, board, operator, hil_config):
    box_id = manual_box["id"]
    known = known_event_ids(api, box_id)
    started = utc_now()
    operator.wait_enter(f"cutia se va deschide; fii pregatit sa deschizi usa in {DOOR_WINDOW_S} s")
    owner_unlock(api, board, box_id, hil_config.slot, "hil test: door left open")
    do_and_wait(operator, board, "deschide usa si LAS-O DESCHISA pana cer altfel", "DOOR_OPENED",
                timeout=DOOR_WINDOW_S + 5)
    opened = wait_new_event(api, box_id, known, "DOOR_OPENED")

    operator.say(f"asteapta cu usa deschisa, alerta vine dupa {DOOR_LEFT_OPEN_S} s (verificare la {DOOR_WATCHDOG_S} s)")
    alert = wait_new_event(api, box_id, known, "DOOR_LEFT_OPEN", DOOR_LEFT_OPEN_S + 2 * DOOR_WATCHDOG_S,
                           detail="is the test stack running with SMARTKEY_DOOR_OPEN_LIMIT 60s? run hil-stack.ps1 up")
    assert occurred_at(alert) == occurred_at(opened) + timedelta(seconds=DOOR_LEFT_OPEN_S), (
        "the alert must carry the moment the limit was crossed")

    #two more runs of the watchdog with the same door still open
    time.sleep(2 * DOOR_WATCHDOG_S + 5)
    alerts = new_events(api, box_id, known, {"DOOR_LEFT_OPEN"})
    assert len(alerts) == 1, f"one open door gave {len(alerts)} DOOR_LEFT_OPEN alerts"
    notices = [item for item in api.notifications() if item["category"] == "DEVICE_DOOR_LEFT_OPEN"
               and parse_iso(item["createdAt"]) >= started - timedelta(seconds=5)]
    assert len(notices) == 1, f"expected one portal notification, found {len(notices)}"

    do_and_wait(operator, board, "acum inchide usa compartimentului", "DOOR_CLOSED")
    wait_slot(api, box_id, hil_config.slot, "CLOSED", "IN_BOX")
