"""a full offline journal: more than 32 door events while the link is cut, then the lost events are reported

the backend does not store droppedEvents, so the count is checked on the events topic seen by the test
"""

import time

import pytest

from hil_tools import serial_log
from hil_tools.person_flow import DOOR_WINDOW_S, do_and_wait, owner_unlock
from hil_tools.waiting import JOURNAL_CAPACITY, link_loss_timeout, reconnect_timeout, wait_until

pytestmark = pytest.mark.hil_manual

#the door starts open, so an odd number of moves ends with it closed; with MODE_CHANGED that makes 36 events
DOOR_MOVES = 35
STEP_S = 60
DOOR_EVENTS = ("DOOR_OPENED", "DOOR_CLOSED")
SENSOR_HINT = ("daca incuietoarea prinde usa la inchidere, tine usa deschisa si actioneaza senzorul usii cu mana "
               "(apasat = inchisa, eliberat = deschisa)")


def _drops(board, since):
    """one 'journal full' line for every event the box dropped"""
    return len(board.log.find_all(serial_log.JOURNAL_FULL, since=since, tag="journal"))


def _reported(mqtt, since):
    """lost events reported on the events topic and the distinct door events received"""
    events = [item.value for item in mqtt.buffer.items("events", since)]
    dropped = sum(event.dropped_events or 0 for event in {e.message_id: e for e in events}.values())
    doors = {event.message_id for event in events if event.type in DOOR_EVENTS}
    return dropped, len(doors)


def test_full_journal_reports_the_lost_events(manual_box, proxy, board, mqtt, api, operator, hil_config):
    operator.wait_enter(f"cutia se va deschide; fii pregatit sa deschizi usa in {DOOR_WINDOW_S} s")
    mqtt_mark = mqtt.buffer.mark()
    owner_unlock(api, board, manual_box["id"], hil_config.slot, "hil test: full offline journal")
    do_and_wait(operator, board, "deschide usa si las-o deschisa", "DOOR_OPENED", timeout=DOOR_WINDOW_S + 5)
    #the journal is empty again once this opening reached the broker
    mqtt.buffer.wait_for("events", lambda event: event.type == "DOOR_OPENED", timeout=30, since=mqtt_mark,
                         what="the online DOOR_OPENED")
    time.sleep(2)

    cut_mark = board.log.mark()
    proxy.cut()
    try:
        board.log.wait_for(r"^mode ONLINE -> DEGRADED$", link_loss_timeout(), since=cut_mark, tag="net",
                           what="mode DEGRADED after the cut")
        operator.say(f"legatura este taiata. urmeaza {DOOR_MOVES} miscari ale usii, cate una pe rand. {SENSOR_HINT}")
        expected = "DOOR_CLOSED"
        for move in range(1, DOOR_MOVES + 1):
            action = "INCHIDE" if expected == "DOOR_CLOSED" else "DESCHIDE"
            do_and_wait(operator, board, f"{move}/{DOOR_MOVES}: {action} usa", expected, timeout=STEP_S)
            expected = "DOOR_OPENED" if expected == "DOOR_CLOSED" else "DOOR_CLOSED"

        restore_mark = board.log.mark()
        pushed = len(board.log.find_all(serial_log.JOURNAL_SAVED, since=cut_mark, tag="journal"))
        offline_drops = _drops(board, cut_mark)
        assert pushed > JOURNAL_CAPACITY, f"only {pushed} events were journaled, the journal never filled"
        assert offline_drops == pushed - JOURNAL_CAPACITY, (
            f"{pushed} events journaled offline, {offline_drops} dropped, expected {pushed - JOURNAL_CAPACITY}")

        report_mark = mqtt.buffer.mark()
        proxy.restore()
        board.log.wait_for(r"^mode DEGRADED -> ONLINE$", reconnect_timeout(), since=cut_mark, tag="net",
                           what="mode ONLINE after the link came back")
        #the MODE_CHANGED ONLINE may itself push one more event out of the full journal
        wait_until(lambda: _reported(mqtt, report_mark)[0] >= _drops(board, cut_mark), 60,
                   "droppedEvents on the events topic", interval=1)
        all_drops = _drops(board, cut_mark)
        expected_doors = JOURNAL_CAPACITY - (all_drops - offline_drops)
        wait_until(lambda: _reported(mqtt, report_mark)[1] >= expected_doors, 120,
                   f"{expected_doors} door events sent from the journal", interval=1)

        dropped, doors = _reported(mqtt, report_mark)
        assert dropped == all_drops, f"droppedEvents says {dropped}, the box logged {all_drops} dropped events"
        assert doors == expected_doors, f"{doors} door events arrived, the journal kept {expected_doors}"
        lost_lines = board.log.find_all(serial_log.EVENTS_LOST, since=restore_mark, tag="net")
        logged = sum(int(serial_log.matches(line, serial_log.EVENTS_LOST).group(1)) for line in lost_lines)
        assert logged == all_drops, f"the log line about lost events says {logged}, expected {all_drops}"
    finally:
        proxy.restore()
