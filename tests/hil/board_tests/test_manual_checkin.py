"""check-in with the real box: which openings start a stay (case A, B and C of the check-in rules)

each test creates a confirmed reservation through the api of the test stack and reads its status back
"""

import pytest

from hil_tools.person_flow import (assert_no_click, assert_one_click, known_event_ids, open_and_return_key,
                                   open_and_take_key, owner_unlock, tap_card, type_code, wait_click,
                                   wait_new_event, wait_screen, wait_slot)
from hil_tools.waiting import COMMAND_ACK_S, wait_until

pytestmark = pytest.mark.hil_manual

READY = "fii pregatit: dupa clic ai 15 s sa deschizi usa"


def _wait_status(api, reservation_id, status, timeout=30):
    wait_until(lambda: api.reservation(reservation_id)["status"] == status, timeout,
               f"the reservation {status}", interval=2,
               detail=lambda: f"status {api.reservation(reservation_id)['status']}")


def _unlocked(board, mark):
    board.log.wait_for(r"^UNLOCK command: ok$", COMMAND_ACK_S, since=mark, tag="app", what="the UNLOCK of the box")
    wait_click(board, mark)
    assert_one_click(board, mark)


def test_a_staff_card_opening_never_checks_in(manual_box, reservations, staff_card, api, board, operator,
                                             hil_config):
    box_id = manual_box["id"]
    reservation = reservations()
    known = known_event_ids(api, box_id)

    mark = tap_card(operator, board, f"apropie cardul de STAFF de cititor; {READY}")
    _unlocked(board, mark)
    open_and_take_key(operator, board)
    wait_new_event(api, box_id, known, "STAFF_CARD_USED")
    wait_slot(api, box_id, hil_config.slot, "CLOSED", "WITH_GUEST")
    assert api.reservation(reservation["id"])["status"] == "CONFIRMED", "a staff card opening checked the guest in"

    mark = tap_card(operator, board, f"apropie din nou cardul de STAFF ca sa pui cheia la loc; {READY}")
    _unlocked(board, mark)
    open_and_return_key(operator, board)
    wait_slot(api, box_id, hil_config.slot, "CLOSED", "IN_BOX")
    assert api.reservation(reservation["id"])["status"] == "CONFIRMED"


def test_b_arrival_pin_door_key_door_checks_in_and_the_pin_is_then_refused(manual_box, reservations, api, board,
                                                                          operator, hil_config):
    box_id = manual_box["id"]
    reservation = reservations()
    codes = api.issue_access_codes(reservation["id"])

    mark = type_code(operator, board, "PIN de sosire", codes.arrival, READY)
    _unlocked(board, mark)
    open_and_take_key(operator, board)
    _wait_status(api, reservation["id"], "CHECKED_IN")
    wait_slot(api, box_id, hil_config.slot, "CLOSED", "WITH_GUEST")

    known = known_event_ids(api, box_id)
    mark = type_code(operator, board, "acelasi PIN de sosire (acum trebuie refuzat)", codes.arrival)
    board.log.wait_for(r"^DENY command: ok$", COMMAND_ACK_S, since=mark, tag="app", what="the DENY of the used pin")
    wait_screen(board, "DENIED", mark)
    assert_no_click(board, mark)
    wait_new_event(api, box_id, known, "SCAN_REJECTED")

    #the check-out with the departure pin leaves the key in the box for the next test
    mark = type_code(operator, board, "PIN de plecare", codes.departure, READY)
    _unlocked(board, mark)
    open_and_return_key(operator, board)
    _wait_status(api, reservation["id"], "CHECKED_OUT")
    wait_slot(api, box_id, hil_config.slot, "CLOSED", "IN_BOX")


def test_c_arrival_pin_with_the_key_already_out_opens_and_alerts(manual_box, reservations, api, board, operator,
                                                                hil_config):
    box_id = manual_box["id"]
    #the key leaves the box through an owner opening while no reservation is running
    operator.wait_enter(f"pregatire: cutia se deschide ca sa scoti cheia; {READY}")
    owner_unlock(api, board, box_id, hil_config.slot, "hil test: take the key out before case C")
    open_and_take_key(operator, board)
    wait_slot(api, box_id, hil_config.slot, "CLOSED", "WITH_GUEST")

    reservation = reservations()
    codes = api.issue_access_codes(reservation["id"])
    known = known_event_ids(api, box_id)
    mark = type_code(operator, board, "PIN de sosire (cheia lipseste din cutie)", codes.arrival, READY)
    _unlocked(board, mark)
    wait_new_event(api, box_id, known, "ARRIVAL_KEY_MISSING")

    open_and_return_key(operator, board)
    wait_slot(api, box_id, hil_config.slot, "CLOSED", "IN_BOX")
    #nobody took a key out of this opening, so the stay has not started and the pin stays unused
    assert api.reservation(reservation["id"])["status"] == "CONFIRMED"
