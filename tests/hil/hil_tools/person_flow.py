"""steps of the tests with a person at the box: tell the person what to do, wait for the real event, check it

the firmware writes one log line for every door and key event ("event DOOR_OPENED"), one for every screen
change and one for the start and the end of every relay pulse; the tests wait for those lines
"""

import re
import secrets
from datetime import timedelta
from pathlib import Path

from . import messages, serial_log
from .box_flow import utc_now
from .operator import PERSON_S
from .secret import Secret
from .waiting import COMMAND_ACK_S, LOCK_PULSE_S, wait_until

#the box clock (sntp or backend) and the pc may differ a little, the serial line is read within 0.2 s
EVENT_TIME_TOLERANCE = timedelta(seconds=10)
#the fsm waits 15 s for the door after the pulse
DOOR_WINDOW_S = 15
#time for an event to travel box -> broker -> backend
BACKEND_S = 30
APP_CONFIG = Path(__file__).resolve().parents[3] / "firmware" / "src" / "app_config.h"


def wrong_code(length=6, avoid=()):
    """a random code that is none of the codes in avoid; shown to the person as a Secret like any code"""
    taken = {code.reveal() for code in avoid if code is not None}
    while True:
        text = "".join(str(secrets.randbelow(10)) for _ in range(length))
        if text not in taken:
            return Secret(text)


def firmware_flag(name, path=APP_CONFIG):
    """True or False from a #define of app_config.h, None when the flag is missing"""
    try:
        text = Path(path).read_text(encoding="utf-8")
    except OSError:
        return None
    match = re.search(rf"^#define {re.escape(name)} (true|false)\s*$", text, re.MULTILINE)
    return None if match is None else match.group(1) == "true"


def do_and_wait(operator, board, instruction, event, timeout=PERSON_S):
    """tells the person what to do and waits for the event line; returns the pc time the line was read"""
    mark = board.log.mark()
    operator.say(instruction)
    board.log.wait_for(rf"^event {event}$", timeout, since=mark, tag="app",
                       what=f"{event} after the instruction {instruction!r}", interval=0.2)
    return utc_now()


def wait_screen(board, screen, mark, timeout=COMMAND_ACK_S):
    return board.log.wait_for(rf"^screen {screen} \(", timeout, since=mark, tag="app", what=f"screen {screen}")


def wait_state(board, before, after, mark, timeout):
    return board.log.wait_for(rf"^state {before} -> {after}$", timeout, since=mark, tag="app",
                              what=f"state {before} -> {after}")


def type_code(operator, board, label, code, hint="", timeout=PERSON_S):
    """shows the code on the terminal and waits until the box took a complete code (# pressed)"""
    mark = board.log.mark()
    operator.show_code(label, code)
    operator.say(f"tasteaza cele {len(code)} cifre pe tastatura cutiei, apoi #. {hint}".strip())
    line = board.log.wait_for(serial_log.CODE_SUBMITTED, timeout, since=mark, tag="app",
                              what="a complete code typed on the keypad")
    digits = int(serial_log.matches(line, serial_log.CODE_SUBMITTED).group(1))
    assert digits == len(code), f"the box received {digits} digits, the code has {len(code)}"
    return mark


def tap_card(operator, board, instruction, timeout=PERSON_S):
    """waits until the reader took a card; the firmware logs only the length of the uid"""
    mark = board.log.mark()
    operator.say(instruction)
    board.log.wait_for(serial_log.CARD_SUBMITTED, timeout, since=mark, tag="app", what="a card read by the box")
    return mark


def wait_click(board, mark, timeout=COMMAND_ACK_S):
    """waits for the end of the relay pulse that started after the mark"""
    board.log.wait_for(serial_log.PULSE_OFF, timeout + LOCK_PULSE_S + 2, since=mark, tag="app",
                       what="the end of the relay pulse")


def clicks(board, mark):
    """number of relay pulses started and ended after the mark"""
    on = board.log.find_all(serial_log.PULSE_ON, since=mark, tag="app")
    off = board.log.find_all(serial_log.PULSE_OFF, since=mark, tag="app")
    return len(on), len(off)


def assert_one_click(board, mark):
    on, off = clicks(board, mark)
    assert (on, off) == (1, 1), f"expected one relay click, saw {on} pulse starts and {off} pulse ends"


def assert_no_click(board, mark):
    on, _ = clicks(board, mark)
    assert on == 0, f"the relay clicked {on} times, the box had to stay locked"


def owner_unlock(api, board, box_id, slot, reason):
    """an owner unlock through the api; returns the serial mark taken before it, once the click ended"""
    mark = board.log.mark()
    api.remote_unlock(box_id, slot, reason)
    wait_click(board, mark)
    return mark


def known_event_ids(api, box_id):
    """a mark for the backend: the ids of the events it already has"""
    return {event["eventId"] for event in api.events(box_id, 100)}


def occurred_at(event):
    return messages.parse_iso(event["occurredAt"])


def new_events(api, box_id, known, types=None):
    """events stored after the mark, oldest first"""
    found = [event for event in api.events(box_id, 100)
             if event["eventId"] not in known and (types is None or event["type"] in types)]
    return sorted(found, key=occurred_at)


def wait_new_event(api, box_id, known, kind, timeout=BACKEND_S, detail=None):
    def check():
        return next(iter(new_events(api, box_id, known, {kind})), None)

    def explain():
        seen = [event["type"] for event in new_events(api, box_id, known)]
        return f"new backend events: {seen or 'none'}" + (f"; {detail}" if detail else "")

    return wait_until(check, timeout, f"{kind} stored in the backend", interval=2, detail=explain)


def assert_moment(event, seen_at, tolerance=EVENT_TIME_TOLERANCE):
    """the backend keeps the moment of the box, close to the moment the test saw the event line"""
    moment = occurred_at(event)
    assert abs(moment - seen_at) <= tolerance, (
        f"{event['type']} occurredAt {event['occurredAt']} is {abs(moment - seen_at).total_seconds():.0f} s "
        f"away from the moment the box logged it")


def slot_ready(slot):
    return slot["doorState"] == "CLOSED" and slot["keyState"] == "IN_BOX"


def wait_slot(api, box_id, slot, door, key, timeout=BACKEND_S):
    def check():
        state = api.slot(box_id, slot)
        return state if state["doorState"] == door and state["keyState"] == key else None

    def detail():
        state = api.slot(box_id, slot)
        return f"backend: door {state['doorState']}, key {state['keyState']}"

    return wait_until(check, timeout, f"the backend seeing door {door} and key {key}", interval=2, detail=detail)


def open_and_take_key(operator, board):
    """after a click: the person opens the door, takes the key and closes; returns the pc moments"""
    return {
        "DOOR_OPENED": do_and_wait(operator, board, f"deschide usa compartimentului (ai {DOOR_WINDOW_S} s)",
                                   "DOOR_OPENED", timeout=DOOR_WINDOW_S + 5),
        "KEY_REMOVED": do_and_wait(operator, board, "scoate cheia din cutie", "KEY_REMOVED"),
        "DOOR_CLOSED": do_and_wait(operator, board, "inchide usa compartimentului", "DOOR_CLOSED"),
    }


def open_and_return_key(operator, board):
    """after a click: the person opens the door, puts the key back and closes; returns the pc moments"""
    return {
        "DOOR_OPENED": do_and_wait(operator, board, f"deschide usa compartimentului (ai {DOOR_WINDOW_S} s)",
                                   "DOOR_OPENED", timeout=DOOR_WINDOW_S + 5),
        "KEY_RETURNED": do_and_wait(operator, board, "pune cheia la loc in cutie", "KEY_RETURNED"),
        "DOOR_CLOSED": do_and_wait(operator, board, "inchide usa compartimentului", "DOOR_CLOSED"),
    }


def make_slot_ready(operator, api, board, box_id, slot):
    """door closed and key in the box as the backend sees them; the person is guided when they are not"""
    state = api.slot(box_id, slot)
    if slot_ready(state):
        return state
    operator.say(f"compartimentul nu este pregatit (backend: usa {state['doorState']}, cheia {state['keyState']})")
    if state["doorState"] == "OPEN":
        do_and_wait(operator, board, "inchide usa compartimentului", "DOOR_CLOSED")
        wait_until(lambda: api.slot(box_id, slot)["doorState"] == "CLOSED", BACKEND_S,
                   "the backend seeing the door closed", interval=2)
        state = api.slot(box_id, slot)
    if state["keyState"] == "WITH_GUEST":
        operator.wait_enter("cheia lipseste dupa backend; cutia se va deschide ca s-o pui la loc. pregateste cheia")
        owner_unlock(api, board, box_id, slot, "hil test: put the key back before the next test")
        open_and_return_key(operator, board)
    return wait_slot(api, box_id, slot, "CLOSED", "IN_BOX")
