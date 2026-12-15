"""mains and battery supervision with a person at the box (power_task.c)

skipped only while POWER_MAINS_ENABLED / POWER_BATTERY_ENABLED are false in firmware/src/app_config.h: a
floating pin would report a false POWER_LOST. both flags are true now (dividers and battery mounted), so these
tests run with -m hil_power and need a person at the board; they are not tested on the board yet
"""

import time

import pytest

from hil_tools.person_flow import firmware_flag, known_event_ids, wait_new_event

MAINS_ENABLED = firmware_flag("POWER_MAINS_ENABLED") is True
BATTERY_ENABLED = MAINS_ENABLED and firmware_flag("POWER_BATTERY_ENABLED") is True

pytestmark = [pytest.mark.hil_power, pytest.mark.hil_manual]

#both tests need the battery channel: without a battery on the rail both channels read 0 V and the firmware
#treats them as disconnected sensors
needs_battery = pytest.mark.skipif(not BATTERY_ENABLED, reason=(
    "POWER_MAINS_ENABLED and POWER_BATTERY_ENABLED must be true in firmware/src/app_config.h: mount the 220k/10k "
    "divider on gpio34, the battery on the rail and its divider, set both flags and upload the firmware first"))

#POWER_MAINS_LOST_MS 3000 and POWER_MAINS_RESTORED_MS 5000, sampled every second, plus the trip to the backend
#after the adapter is unplugged the xl4015 output capacitors discharge only through the divider (about 230 kohm),
#so the voltage on the divider falls in tens of seconds, not in the 3 s of the firmware wait
MAINS_LOST_S = 90
MAINS_RESTORED_S = 5 + 2 + 15
MAINS_LOST_SLOW_HINT = (
    "the mains voltage can stay above the threshold for tens of seconds after the unplug, because the xl4015 "
    "capacitors discharge only through the divider (about 230 kohm); if this keeps happening, the hardware fix "
    "is a discharge resistor of about 4.7 kohm on the xl4015 output, before D1")
#POWER_BATTERY_LOW_MS 30000
BATTERY_LOW_S = 30 + 2 + 15
#no second event may follow while the supply stays as it is
SETTLE_S = 15


def _single(api, box_id, known, kind):
    events = [event for event in api.events(box_id, 100) if event["eventId"] not in known and event["type"] == kind]
    assert len(events) == 1, f"expected one {kind}, the backend has {len(events)}"


@needs_battery
def test_unplugged_adapter_gives_power_lost_then_power_restored(manual_box, api, board, operator):
    box_id = manual_box["id"]
    operator.say("placa ramane alimentata prin USB de la PC; scoti doar cablul adaptorului de 19,5 V "
                 "(dupa el vine XL4015, aproximativ 14 V)")
    operator.say("conditie: bateria trebuie sa fie montata pe sina de alimentare si POWER_BATTERY_ENABLED sa fie "
                 "true; fara baterie ambele canale citesc 0 V, firmware-ul le trateaza ca senzori deconectati "
                 "si nu emite POWER_LOST")
    if not operator.ask_yes_no("bateria este montata pe sina de alimentare?"):
        pytest.skip("the battery is not on the supply rail, without it both channels read 0 V and no POWER_LOST is sent")
    known = known_event_ids(api, box_id)
    operator.wait_enter("scoate acum cablul adaptorului de 19,5 V")
    wait_new_event(api, box_id, known, "POWER_LOST", MAINS_LOST_S, detail=MAINS_LOST_SLOW_HINT)
    operator.check("ecranul arata FARA CURENT?", "the idle screen does not show the lost mains")

    operator.wait_enter("pune la loc cablul adaptorului de 19,5 V")
    wait_new_event(api, box_id, known, "POWER_RESTORED", MAINS_RESTORED_S)
    time.sleep(SETTLE_S)
    _single(api, box_id, known, "POWER_LOST")
    _single(api, box_id, known, "POWER_RESTORED")


@needs_battery
def test_low_battery_gives_one_battery_low(manual_box, api, board, operator):
    box_id = manual_box["id"]
    operator.steps((
        "in locul bateriei foloseste o sursa reglabila, pornita la 12,5 V",
        "scoate cablul adaptorului de 19,5 V, cutia merge de pe sursa reglabila",
        "coboara tensiunea sursei la 11,5 V (sub pragul de 11,8 V) si las-o asa cel putin 30 s",
    ))
    known = known_event_ids(api, box_id)
    operator.wait_enter("dupa ce ai coborat tensiunea la 11,5 V")
    wait_new_event(api, box_id, known, "BATTERY_LOW", BATTERY_LOW_S)
    #the adapter is out, so the mains is lost too and the screen shows both notes
    operator.check("ecranul arata FARA CURENT BAT SLABA?", "the idle screen does not show the lost mains with the low battery")
    time.sleep(SETTLE_S)
    _single(api, box_id, known, "BATTERY_LOW")
    operator.wait_enter("ridica tensiunea la 13,3 V (ca sina cu adaptor) si pune la loc cablul adaptorului de 19,5 V")
