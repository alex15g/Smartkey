"""the steps with a person at the box, against a log buffer and a fake api; no board, no person"""

from datetime import datetime, timezone

import pytest

from hil_tools import person_flow
from hil_tools.secret import Secret
from hil_tools.serial_log import LogBuffer
from hil_tools.waiting import HilTimeout


class FakeBoard:
    def __init__(self):
        self.log = LogBuffer()


class ActingOperator:
    """a person who does at once what is asked: each instruction makes the board log the given lines"""

    def __init__(self, board, reactions):
        self.board = board
        self.reactions = list(reactions)
        self.said = []
        self.shown = []

    def say(self, text):
        self.said.append(text)
        for line in self.reactions.pop(0) if self.reactions else ():
            self.board.log.append(line)

    def show_code(self, label, secret):
        self.shown.append(label)


def test_a_wrong_code_avoids_the_real_codes():
    real = Secret("123456")
    codes = [person_flow.wrong_code(avoid=(real, None)) for _ in range(50)]
    assert all(len(code) == 6 and code.reveal().isdigit() and code.reveal() != "123456" for code in codes)


def test_firmware_flags_are_read_from_app_config(tmp_path):
    header = tmp_path / "app_config.h"
    header.write_text("#define POWER_MAINS_ENABLED true\n#define POWER_BATTERY_ENABLED false\n", encoding="utf-8")
    assert person_flow.firmware_flag("POWER_MAINS_ENABLED", header) is True
    assert person_flow.firmware_flag("POWER_BATTERY_ENABLED", header) is False
    assert person_flow.firmware_flag("MISSING", header) is None
    assert person_flow.firmware_flag("POWER_MAINS_ENABLED", tmp_path / "none.h") is None
    #the real header of the firmware has both flags
    assert person_flow.firmware_flag("POWER_MAINS_ENABLED") in (True, False)
    assert person_flow.firmware_flag("POWER_BATTERY_ENABLED") in (True, False)


def test_one_click_needs_one_start_and_one_end():
    board = FakeBoard()
    mark = board.log.mark()
    board.log.append("I (100) app: lock pulse on, 1000 ms")
    board.log.append("I (1110) app: lock pulse off")
    person_flow.assert_one_click(board, mark)
    board.log.append("I (5000) app: lock pulse on, 1000 ms")
    with pytest.raises(AssertionError, match="2 pulse starts and 1 pulse ends"):
        person_flow.assert_one_click(board, mark)
    with pytest.raises(AssertionError, match="clicked 2 times"):
        person_flow.assert_no_click(board, mark)


def test_do_and_wait_returns_when_the_event_is_logged():
    board = FakeBoard()
    person = ActingOperator(board, [["I (10) app: event DOOR_OPENED"]])
    seen = person_flow.do_and_wait(person, board, "deschide usa", "DOOR_OPENED", timeout=2)
    assert seen.tzinfo is timezone.utc and person.said == ["deschide usa"]


def test_do_and_wait_names_the_missing_event():
    board = FakeBoard()
    person = ActingOperator(board, [["I (10) app: event KEY_REMOVED"]])
    with pytest.raises(HilTimeout, match="DOOR_CLOSED after the instruction 'inchide usa'"):
        person_flow.do_and_wait(person, board, "inchide usa", "DOOR_CLOSED", timeout=0.3)


def test_type_code_shows_the_code_and_checks_the_digit_count():
    board = FakeBoard()
    person = ActingOperator(board, [["I (10) app: code submitted, 6 digits"], ["I (20) app: code submitted, 5 digits"]])
    person_flow.type_code(person, board, "PIN de sosire", Secret("123456"), timeout=2)
    assert person.shown == ["PIN de sosire"] and all("123456" not in text for text in person.said)
    with pytest.raises(AssertionError, match="received 5 digits, the code has 6"):
        person_flow.type_code(person, board, "PIN de sosire", Secret("123456"), timeout=2)


class FakeApi:
    def __init__(self, events, slot=None):
        self._events = events
        self._slot = slot

    def events(self, box_id, limit):
        return list(self._events)

    def slot(self, box_id, slot):
        return self._slot


def event(event_id, kind, at):
    return {"eventId": event_id, "type": kind, "occurredAt": at}


def test_new_events_skip_the_known_ones_and_come_oldest_first():
    api = FakeApi([event("c", "DOOR_CLOSED", "2026-12-03T10:00:09.5Z"), event("b", "DOOR_OPENED", "2026-12-03T10:00:01Z"),
                   event("a", "DOOR_OPENED", "2026-12-03T09:00:00Z")])
    assert [item["eventId"] for item in person_flow.new_events(api, "box", {"a"})] == ["b", "c"]
    assert [item["eventId"] for item in person_flow.new_events(api, "box", {"a"}, {"DOOR_CLOSED"})] == ["c"]
    found = person_flow.wait_new_event(api, "box", {"a"}, "DOOR_OPENED", timeout=1)
    assert found["eventId"] == "b"


def test_a_moment_far_from_the_log_line_fails():
    seen = datetime(2026, 12, 3, 10, 0, 5, tzinfo=timezone.utc)
    person_flow.assert_moment(event("a", "DOOR_OPENED", "2026-12-03T10:00:00Z"), seen)
    with pytest.raises(AssertionError, match="DOOR_OPENED occurredAt .* is 20 s away"):
        person_flow.assert_moment(event("a", "DOOR_OPENED", "2026-12-03T09:59:45Z"), seen)


def test_a_ready_slot_needs_nothing_from_the_person():
    api = FakeApi([], {"slotNumber": 1, "doorState": "CLOSED", "keyState": "IN_BOX"})
    person = ActingOperator(FakeBoard(), [])
    assert person_flow.make_slot_ready(person, api, None, "box", 1)["keyState"] == "IN_BOX"
    assert person.said == []
