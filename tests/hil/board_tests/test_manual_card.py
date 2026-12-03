"""rfid cards tapped by a person: the registered staff card opens, an unknown card is refused

the uid of the staff card comes from HIL_STAFF_CARD_UID and is sent only to the api of the test stack
"""

import pytest

from hil_tools.person_flow import (assert_no_click, assert_one_click, known_event_ids, tap_card, wait_click,
                                   wait_new_event, wait_screen, wait_state)
from hil_tools.waiting import COMMAND_ACK_S, unlock_cycle_timeout, wait_until

pytestmark = pytest.mark.hil_manual

LEAVE_DOOR = "NU deschide usa: cutia se incuie singura dupa 15 s"


def _uid_in_serial_log(board, uid, mark):
    """True when the uid shows up in any form; the answer never contains the uid itself"""
    text = uid.reveal()
    pairs = [text[i:i + 2] for i in range(0, len(text), 2)]
    forms = {text, text.lower(), ":".join(pairs), " ".join(pairs), ":".join(pairs).lower()}
    return any(form in line.text for line in board.log.lines(mark) for form in forms)


def test_registered_staff_card_opens(manual_box, staff_card, api, board, operator, hil_config):
    box_id = manual_box["id"]
    known = known_event_ids(api, box_id)
    mark = tap_card(operator, board, f"apropie cardul de STAFF de cititor. {LEAVE_DOOR}")
    board.log.wait_for(r"^UNLOCK command: ok$", COMMAND_ACK_S, since=mark, tag="app", what="the UNLOCK of the card")
    wait_click(board, mark)
    wait_state(board, "WAITING_DOOR_OPEN", "LOCKED", mark, unlock_cycle_timeout())
    assert_one_click(board, mark)
    wait_new_event(api, box_id, known, "STAFF_CARD_USED")
    wait_until(lambda: any(card["id"] == staff_card["id"] and card["lastUsedAt"] for card in api.staff_cards()),
               30, "the backend marking the staff card as used", interval=2)
    assert not _uid_in_serial_log(board, hil_config.staff_card_uid, mark), "the card uid appeared in the serial log"


def test_unknown_card_is_refused(manual_box, api, board, operator):
    box_id = manual_box["id"]
    known = known_event_ids(api, box_id)
    mark = tap_card(operator, board, "apropie un card sau un tag care NU este inregistrat (nu cardul de staff)")
    board.log.wait_for(r"^DENY command: ok$", COMMAND_ACK_S, since=mark, tag="app", what="the DENY of the card")
    wait_screen(board, "CARD_DENIED", mark)
    assert_no_click(board, mark)
    wait_new_event(api, box_id, known, "STAFF_CARD_REJECTED")
