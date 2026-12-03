"""codes typed by a person: the arrival pin of a reservation online, a wrong code, a backup code offline

every code is shown only on the terminal, at the moment the person needs it
"""

import pytest

from hil_tools import serial_log
from hil_tools.box_flow import utc_now
from hil_tools.person_flow import (assert_moment, assert_no_click, assert_one_click, known_event_ids,
                                   new_events, occurred_at, type_code, wait_click, wait_new_event, wait_screen,
                                   wait_state, wrong_code)
from hil_tools.waiting import (COMMAND_ACK_S, OFFLINE_CHECK_S, link_loss_timeout, reconnect_timeout,
                               unlock_cycle_timeout, wait_until)

pytestmark = pytest.mark.hil_manual

LEAVE_DOOR = "NU deschide usa: cutia se incuie singura dupa 15 s."
SYNC_S = COMMAND_ACK_S + 15


def test_arrival_pin_opens_online_and_a_wrong_code_is_refused(manual_box, reservations, api, board, operator):
    box_id = manual_box["id"]
    reservation = reservations()
    codes = api.issue_access_codes(reservation["id"])
    known = known_event_ids(api, box_id)

    mark = type_code(operator, board, "PIN de sosire", codes.arrival, LEAVE_DOOR)
    board.log.wait_for(r"^UNLOCK command: ok$", COMMAND_ACK_S, since=mark, tag="app", what="the UNLOCK of the pin")
    wait_click(board, mark)
    wait_screen(board, "OPEN", mark)
    wait_state(board, "WAITING_DOOR_OPEN", "LOCKED", mark, unlock_cycle_timeout())
    assert_one_click(board, mark)
    wait_new_event(api, box_id, known, "SCAN_ACCEPTED")
    #the arrival pin is used up only by the check-in, the door stayed closed
    assert api.reservation(reservation["id"])["status"] == "CONFIRMED"

    known = known_event_ids(api, box_id)
    wrong = wrong_code(avoid=(codes.arrival, codes.departure))
    mark = type_code(operator, board, "cod GRESIT", wrong)
    board.log.wait_for(r"^DENY command: ok$", COMMAND_ACK_S, since=mark, tag="app", what="the DENY of the wrong code")
    wait_screen(board, "DENIED", mark)
    assert_no_click(board, mark)
    rejected = wait_new_event(api, box_id, known, "SCAN_REJECTED")
    assert rejected["detail"] == "DENIED"


def _wait_saved_list(board, mark):
    board.log.wait_for(serial_log.SAVED_CODE_LIST, SYNC_S, since=mark, tag="app", what="the code list saved by the box")


def test_backup_code_opens_offline_and_is_reported_after_the_reconnect(manual_box, api, board, mqtt, proxy,
                                                                        operator, hil_config):
    box_id = manual_box["id"]
    api.revoke_test_codes(box_id)
    log_mark = board.log.mark()
    created, code = api.create_backup_code_for_person(box_id, hil_config.slot)
    try:
        _wait_saved_list(board, log_mark)
        known = known_event_ids(api, box_id)
        mqtt_mark = mqtt.buffer.mark()
        cut_mark = board.log.mark()
        proxy.cut()
        board.log.wait_for(r"^mode ONLINE -> DEGRADED$", link_loss_timeout(), since=cut_mark, tag="net",
                           what="mode DEGRADED after the cut")
        operator.say("legatura cutiei cu broker-ul este taiata, cutia verifica singura codul (cateva secunde)")

        mark = type_code(operator, board, "cod de REZERVA", code, LEAVE_DOOR)
        result = board.log.wait_for(serial_log.OFFLINE_RESULT, OFFLINE_CHECK_S + 5, since=mark, tag="app",
                                    what="the result of the offline check")
        assert serial_log.matches(result, serial_log.OFFLINE_RESULT).group(1) == "accepted", (
            "the box refused the backup code; check that it was typed exactly as shown")
        accepted_at = utc_now()
        wait_click(board, mark)
        wait_state(board, "WAITING_DOOR_OPEN", "LOCKED", mark, unlock_cycle_timeout())
        assert_one_click(board, mark)

        proxy.restore()
        board.log.wait_for(r"^mode DEGRADED -> ONLINE$", reconnect_timeout(), since=cut_mark, tag="net",
                           what="mode ONLINE after the link came back")
        report = mqtt.buffer.wait_for("events", lambda event: event.type == "OFFLINE_CODE_USED", timeout=30,
                                      since=mqtt_mark, what="OFFLINE_CODE_USED after the reconnect").value
        assert report.late is True
        stored = wait_new_event(api, box_id, known, "OFFLINE_CODE_USED")
        assert_moment(stored, accepted_at)
        assert occurred_at(stored) == report.occurred_at
        wait_new_event(api, box_id, known, "BACKUP_CODE_USED")
        wait_until(lambda: any(item["id"] == created["id"] and item["usedAt"] for item in api.backup_codes(box_id)),
                   30, "the backend marking the backup code as used")
        assert len(new_events(api, box_id, known, {"OFFLINE_CODE_USED"})) == 1, "the use was stored twice"
    finally:
        proxy.restore()
        api.revoke_test_codes(box_id)
