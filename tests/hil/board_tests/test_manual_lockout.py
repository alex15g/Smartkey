"""five wrong codes typed by a person lock the keypad for five minutes, in the box and in the backend"""

import time
from datetime import timedelta

import pytest

from hil_tools.box_flow import utc_now
from hil_tools.person_flow import (assert_no_click, known_event_ids, new_events, occurred_at, owner_unlock,
                                   type_code, wait_new_event, wait_screen, wait_state, wrong_code)
from hil_tools.waiting import COMMAND_ACK_S, LOCKOUT_S, MAX_DENIALS, unlock_cycle_timeout

pytestmark = [pytest.mark.hil_manual, pytest.mark.hil_slow]

#the pc measures the lockout with the serial lines, read every half second
LOCKOUT_TOLERANCE_S = 10


def _wait_for_an_empty_window(api, box_id, operator):
    """refusals of earlier tests in the last 5 minutes would lock the backend before the fifth code"""
    window = timedelta(seconds=LOCKOUT_S + 10)
    recent = [occurred_at(event) for event in api.events(box_id, 100) if event["type"] == "SCAN_REJECTED"
              and occurred_at(event) > utc_now() - window]
    if recent:
        pause = (max(recent) + window - utc_now()).total_seconds()
        operator.say(f"astept {pause:.0f} s, refuzurile recente trebuie sa iasa din fereastra de 5 minute")
        time.sleep(max(pause, 0))


def test_five_wrong_codes_lock_the_box_for_five_minutes(manual_box, api, board, operator, hil_config):
    box_id = manual_box["id"]
    _wait_for_an_empty_window(api, box_id, operator)
    #an unlock clears the refusals the box counted in earlier tests
    operator.say("cutia se deschide o data ca sa uite refuzurile vechi. NU deschide usa")
    mark = owner_unlock(api, board, box_id, hil_config.slot, "hil test: clear the refusals before the lockout")
    wait_state(board, "WAITING_DOOR_OPEN", "LOCKED", mark, unlock_cycle_timeout())

    known = known_event_ids(api, box_id)
    first_mark = board.log.mark()
    for attempt in range(1, MAX_DENIALS + 1):
        mark = type_code(operator, board, f"cod GRESIT {attempt}/{MAX_DENIALS}", wrong_code())
        board.log.wait_for(r"^DENY command: ok$", COMMAND_ACK_S, since=mark, tag="app",
                           what=f"the DENY of wrong code {attempt}")
        if attempt < MAX_DENIALS:
            wait_screen(board, "DENIED", mark)
    wait_state(board, "VALIDATING", "LOCKOUT", mark, 5)
    locked_at = time.monotonic()
    wait_screen(board, "LOCKED_OUT", mark, 5)
    assert_no_click(board, first_mark)
    wait_new_event(api, box_id, known, "ACCESS_LOCKED_OUT")

    operator.check("ecranul arata BLOCAT, PREA MULTE INCERCARI si ASTEAPTA mm:ss, iar timpul scade?",
                   "the lockout screen is not shown")
    keys_mark = board.log.mark()
    operator.wait_enter("apasa acum cateva taste pe cutie (de exemplu 1 2 3 #); cutia trebuie sa le ignore")
    board.log.assert_absent(r"^state LOCKOUT ->", since=keys_mark, tag="app",
                            what="the keypad worked during the lockout")

    operator.say("asteapta deblocarea, in total 5 minute de la al cincilea cod")
    wait_state(board, "LOCKOUT", "LOCKED", mark, LOCKOUT_S + LOCKOUT_TOLERANCE_S)
    lasted = time.monotonic() - locked_at
    assert abs(lasted - LOCKOUT_S) <= LOCKOUT_TOLERANCE_S, f"the lockout lasted {lasted:.0f} s, not {LOCKOUT_S} s"
    alerts = new_events(api, box_id, known, {"ACCESS_LOCKED_OUT"})
    assert len(alerts) == 1, f"expected one ACCESS_LOCKED_OUT alert, the backend has {len(alerts)}"

    mark = board.log.mark()
    operator.say("apasa o cifra, apoi * (anulare); tastatura trebuie sa mearga din nou")
    wait_state(board, "LOCKED", "INPUT", mark, 120)
    wait_state(board, "INPUT", "LOCKED", mark, 60)
    assert_no_click(board, first_mark)
