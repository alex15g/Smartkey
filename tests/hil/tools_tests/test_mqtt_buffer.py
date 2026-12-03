"""the buffer of received messages, fed with the contract examples instead of a broker"""

import json
from pathlib import Path

import pytest

from hil_tools import messages
from hil_tools.mqtt_observer import MessageBuffer
from hil_tools.waiting import HilTimeout

EXAMPLES = json.loads((Path(__file__).parent.parent / "samples" / "messages.json").read_text(encoding="utf-8"))


def payload(name):
    return json.dumps(EXAMPLES[name]).encode("utf-8")


def test_messages_are_parsed_by_channel():
    buffer = MessageBuffer(clock=lambda: 1.0)
    buffer.add("status", payload("status_heartbeat"), retained=True)
    buffer.add("events", payload("event_online"))
    buffer.add("acks", payload("ack_ok"))
    buffer.add("commands", payload("command_time"))
    kinds = [type(item.value) for item in buffer.items()]
    assert kinds == [messages.Status, messages.Event, messages.Ack, messages.CommandSummary]
    assert buffer.items("status")[0].retained


def test_the_scan_channel_is_ignored():
    buffer = MessageBuffer()
    assert buffer.add("scan", b'{"messageId":"x","slot":1,"code":"123456"}') is None
    assert buffer.items() == []


def test_a_code_list_is_never_kept():
    buffer = MessageBuffer()
    item = buffer.add("commands", payload("command_sync_codes"))
    assert item.value.type == "SYNC_CODES"
    assert "c2FsdC1leGFtcGxl" not in repr(buffer.items())


def test_invalid_messages_are_kept_apart_with_the_reason_only():
    buffer = MessageBuffer()
    buffer.add("events", b'{"messageId":"123456","type":"MODE_CHANGED"}')
    assert buffer.items("events") == []
    broken = buffer.invalid()
    assert len(broken) == 1 and broken[0].error == "messageId is not a uuid"
    assert "123456" not in repr(broken)


def test_find_skips_retained_messages_unless_asked():
    buffer = MessageBuffer()
    buffer.add("status", payload("status_last_will"), retained=True)
    assert buffer.find("status", lambda s: not s.online) is None
    assert buffer.find("status", lambda s: not s.online, include_retained=True) is not None


def test_marks_limit_the_search():
    buffer = MessageBuffer()
    buffer.add("events", payload("event_online"))
    mark = buffer.mark()
    assert buffer.find("events", since=mark) is None
    buffer.add("events", payload("event_degraded_late"))
    assert buffer.find("events", since=mark).value.detail == "DEGRADED"


def test_wait_for_times_out_with_what_was_seen():
    buffer = MessageBuffer()
    buffer.add("acks", payload("ack_expired"))
    buffer.add("events", b"not json")
    now = [0.0]

    def sleep(seconds):
        now[0] += seconds

    with pytest.raises(HilTimeout) as failure:
        buffer.wait_for("acks", lambda ack: ack.status == "OK", timeout=3, what="the ok ack",
                        clock=lambda: now[0], sleep=sleep)
    text = str(failure.value)
    assert "the ok ack did not happen within 3 s" in text
    assert "ack REJECTED expired" in text and "events: payload is not json" in text
