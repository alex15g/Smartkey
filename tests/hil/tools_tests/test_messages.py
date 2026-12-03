"""message parsing and building on the contract examples, without a broker"""

import json
from datetime import datetime, timezone
from pathlib import Path

import pytest

from hil_tools import messages
from hil_tools.messages import MessageError

EXAMPLES = json.loads((Path(__file__).parent.parent / "samples" / "messages.json").read_text(encoding="utf-8"))


def example(name, **changes):
    data = dict(EXAMPLES[name])
    data.update(changes)
    return json.dumps(data).encode("utf-8")


def without(name, field):
    data = dict(EXAMPLES[name])
    del data[field]
    return json.dumps(data)


def test_topics_of_the_box():
    assert messages.topic("hil-box-01", "acks") == "smartkey/devices/hil-box-01/acks"
    assert messages.channel_of("smartkey/devices/hil-box-01/status") == "status"
    assert messages.channel_of("smartkey/other/hil-box-01/status") is None


def test_the_scan_topic_can_never_be_built():
    with pytest.raises(ValueError, match="scan"):
        messages.topic("hil-box-01", "scan")


@pytest.mark.parametrize("device_id", ["", "box/1", "box+", "#", "a" * 65, "box 1"])
def test_unsafe_device_ids_are_refused(device_id):
    with pytest.raises(ValueError):
        messages.topic(device_id, "status")


def test_iso_times():
    assert messages.parse_iso("2026-12-03T10:00:00Z") == datetime(2026, 12, 3, 10, 0, tzinfo=timezone.utc)
    assert messages.parse_iso("2026-12-03T10:00:00.123456789Z").microsecond == 123456
    assert messages.format_iso(datetime(2026, 12, 3, 12, 0, tzinfo=timezone.utc)) == "2026-12-03T12:00:00Z"
    for wrong in ("2026-12-03 10:00:00", "2026-12-03T10:00:00+02:00", "2026-12-03T10:00:00", None, 5):
        with pytest.raises(MessageError):
            messages.parse_iso(wrong)


def test_heartbeat_snapshot_and_last_will():
    heartbeat = messages.parse_status(example("status_heartbeat"))
    assert (heartbeat.online, heartbeat.mode, heartbeat.slots) == (True, "ONLINE", None)
    snapshot = messages.parse_status(example("status_snapshot"))
    assert snapshot.slots == (messages.SlotState(slot=1, door_open=False, key_present=True),)
    assert messages.parse_status(example("status_without_clock")).at is None
    assert messages.parse_status(example("status_last_will")).online is False


@pytest.mark.parametrize("payload", [
    example("status_heartbeat", mode="OFFLINE"),
    example("status_heartbeat", online="yes"),
    without("status_heartbeat", "firmware"),
    example("status_without_clock", slots=[{"slot": 1}]),
    example("status_snapshot", slots=[{"slot": 0}]),
    example("status_snapshot", slots=[{"slot": 1, "doorOpen": "no"}]),
    b"[]",
    b"not json",
    b"\xff\xfe",
])
def test_broken_status_is_refused(payload):
    with pytest.raises(MessageError):
        messages.parse_status(payload)


def test_events_with_the_optional_fields():
    degraded = messages.parse_event(example("event_degraded_late"))
    assert (degraded.type, degraded.detail, degraded.previous_mode, degraded.late, degraded.dropped_events) == (
        "MODE_CHANGED", "DEGRADED", "ONLINE", True, 3)
    assert degraded.slot is None
    old = messages.parse_event(example("event_door_opened_old_firmware"))
    assert (old.slot, old.late, old.previous_mode) == (1, False, None)


def test_offline_code_report_keeps_no_code_ref():
    event = messages.parse_event(example("event_offline_code_used"))
    assert event.type == "OFFLINE_CODE_USED"
    assert "codeRef" not in repr(event) and EXAMPLES["event_offline_code_used"]["codeRef"] not in repr(event)


@pytest.mark.parametrize("payload", [
    example("event_online", messageId="not-a-uuid"),
    example("event_online", type="OPENED"),
    example("event_online", detail="OFFLINE"),
    example("event_online", previousMode="SLEEPING"),
    example("event_online", late="true"),
    example("event_degraded_late", droppedEvents=0),
    without("event_online", "occurredAt"),
])
def test_broken_events_are_refused(payload):
    with pytest.raises(MessageError):
        messages.parse_event(payload)


def test_acks():
    ok = messages.parse_ack(example("ack_ok"))
    assert (ok.status, ok.reason) == ("OK", None)
    expired = messages.parse_ack(example("ack_expired"))
    assert (expired.status, expired.reason) == ("REJECTED", "expired")


@pytest.mark.parametrize("payload", [
    example("ack_ok", status="DONE"),
    example("ack_ok", reason="busy"),
    example("ack_expired", reason=None),
    example("ack_ok", commandId="94d6"),
])
def test_broken_acks_are_refused(payload):
    with pytest.raises(MessageError):
        messages.parse_ack(payload)


def test_error_text_never_contains_the_payload():
    secret_like = "123456"
    with pytest.raises(MessageError) as failure:
        messages.parse_event(json.dumps({"messageId": secret_like, "type": "MODE_CHANGED"}))
    assert secret_like not in str(failure.value)


def test_command_summary_keeps_only_harmless_fields():
    time_command = messages.summarize_command(example("command_time"))
    assert (time_command.type, time_command.epoch_seconds) == ("TIME", 1796292000)
    unlock = messages.summarize_command(example("command_unlock_owner"))
    assert (unlock.type, unlock.slot, unlock.source, unlock.epoch_seconds) == ("UNLOCK", 1, "OWNER", None)
    sync = messages.summarize_command(example("command_sync_codes"))
    assert sync.type == "SYNC_CODES"
    kept = repr(sync)
    for secret in ("salt", "hash", "codes", "c2FsdC1leGFtcGxl", "PBKDF2"):
        assert secret not in kept


def test_command_summary_of_odd_values():
    odd = messages.summarize_command(json.dumps({"commandId": 5, "type": "TIME", "epochSeconds": True, "slot": "1"}))
    assert (odd.command_id, odd.epoch_seconds, odd.slot) == (None, None, None)


def test_built_commands_look_like_the_backend_ones():
    issued = datetime(2026, 12, 3, 10, 0, tzinfo=timezone.utc)
    command_id, payload = messages.build_command("UNLOCK", slot=1, source="OWNER", issued_at=issued,
                                                 expires_at="2026-12-03T10:01:30Z")
    data = json.loads(payload)
    assert messages.is_uuid(command_id) and data["commandId"] == command_id
    assert data == {"commandId": command_id, "type": "UNLOCK", "slot": 1, "issuedAt": "2026-12-03T10:00:00Z",
                    "expiresAt": "2026-12-03T10:01:30Z", "source": "OWNER"}
    same_id, _ = messages.build_command("UNLOCK", command_id=command_id)
    assert same_id == command_id
    _, time_payload = messages.build_command("TIME", epochSeconds=1735689600)
    assert set(json.loads(time_payload)) == {"commandId", "type", "epochSeconds"}
