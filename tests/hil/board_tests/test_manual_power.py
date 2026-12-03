"""mains and battery supervision with a person at the box (power_task.c)

skipped while POWER_MAINS_ENABLED / POWER_BATTERY_ENABLED are false in firmware/src/app_config.h: the
dividers on gpio34 and the battery input are not built yet, a floating pin would report a false POWER_LOST.
after the circuit is built, the flags are set and the firmware is uploaded, these tests run with -m hil_power
"""

import time

import pytest

from hil_tools.person_flow import firmware_flag, known_event_ids, wait_new_event

MAINS_ENABLED = firmware_flag("POWER_MAINS_ENABLED") is True
BATTERY_ENABLED = MAINS_ENABLED and firmware_flag("POWER_BATTERY_ENABLED") is True

pytestmark = [pytest.mark.hil_power, pytest.mark.hil_manual]

needs_mains = pytest.mark.skipif(not MAINS_ENABLED, reason=(
    "POWER_MAINS_ENABLED is false in firmware/src/app_config.h: mount the 220k/10k divider on gpio34, "
    "set the flag and upload the firmware first"))
needs_battery = pytest.mark.skipif(not BATTERY_ENABLED, reason=(
    "POWER_BATTERY_ENABLED (with POWER_MAINS_ENABLED) is false in firmware/src/app_config.h: mount the battery "
    "and its divider, set both flags and upload the firmware first"))

#POWER_MAINS_LOST_MS 3000 and POWER_MAINS_RESTORED_MS 5000, sampled every second, plus the trip to the backend
MAINS_LOST_S = 3 + 2 + 15
MAINS_RESTORED_S = 5 + 2 + 15
#POWER_BATTERY_LOW_MS 30000
BATTERY_LOW_S = 30 + 2 + 15
#no second event may follow while the supply stays as it is
SETTLE_S = 15


def _single(api, box_id, known, kind):
    events = [event for event in api.events(box_id, 100) if event["eventId"] not in known and event["type"] == kind]
    assert len(events) == 1, f"expected one {kind}, the backend has {len(events)}"


@needs_mains
def test_unplugged_adapter_gives_power_lost_then_power_restored(manual_box, api, board, operator):
    box_id = manual_box["id"]
    operator.say("placa ramane alimentata prin USB de la PC; scoti doar cablul adaptorului de 12 V")
    known = known_event_ids(api, box_id)
    operator.wait_enter("scoate acum cablul adaptorului de 12 V")
    wait_new_event(api, box_id, known, "POWER_LOST", MAINS_LOST_S)
    operator.check("ecranul arata FARA CURENT?", "the idle screen does not show the lost mains")

    operator.wait_enter("pune la loc cablul adaptorului de 12 V")
    wait_new_event(api, box_id, known, "POWER_RESTORED", MAINS_RESTORED_S)
    time.sleep(SETTLE_S)
    _single(api, box_id, known, "POWER_LOST")
    _single(api, box_id, known, "POWER_RESTORED")


@needs_battery
def test_low_battery_gives_one_battery_low(manual_box, api, board, operator):
    box_id = manual_box["id"]
    operator.steps((
        "in locul bateriei foloseste o sursa reglabila, pornita la 12,5 V",
        "scoate cablul adaptorului de 12 V, cutia merge de pe sursa reglabila",
        "coboara tensiunea sursei la 10,8 V si las-o asa cel putin 30 s",
    ))
    known = known_event_ids(api, box_id)
    operator.wait_enter("dupa ce ai coborat tensiunea la 10,8 V")
    wait_new_event(api, box_id, known, "BATTERY_LOW", BATTERY_LOW_S)
    operator.check("ecranul arata BATERIE SLABA?", "the idle screen does not show the low battery")
    time.sleep(SETTLE_S)
    _single(api, box_id, known, "BATTERY_LOW")
    operator.wait_enter("ridica tensiunea la 12,5 V si pune la loc cablul adaptorului")
