"""commands to the box: a real UNLOCK through the backend, and refused commands published by the test

the negative commands are published straight on the commands topic of the test broker, as the backend
would; the backend of the test stack only logs their acks as acks for unknown commands
"""

from datetime import timedelta

import pytest

from hil_tools import messages
from hil_tools.box_flow import PULSE, assert_no_pulse, utc_now, wait_boot, wait_online_after_boot
from hil_tools.waiting import COMMAND_ACK_S, unlock_cycle_timeout, wait_until

pytestmark = pytest.mark.hil_auto

UNLOCK_REASON = "hil test: owner unlock with the door closed"


def _ack_for(mqtt, command_id, since):
    return mqtt.buffer.wait_for("acks", lambda ack: ack.command_id == command_id, timeout=COMMAND_ACK_S,
                                since=since, what=f"the ack of command {command_id}").value


def _send(mqtt, board, kind, **fields):
    """publishes one test command; returns its id, its ack and the serial mark taken before it"""
    command_id, payload = messages.build_command(kind, **fields)
    mark = mqtt.buffer.mark()
    log_mark = board.log.mark()
    mqtt.publish_command(payload)
    return command_id, _ack_for(mqtt, command_id, mark), log_mark


def _valid_window():
    now = utc_now()
    return {"issued_at": now, "expires_at": now + timedelta(seconds=60)}


def _expired_window():
    now = utc_now()
    return {"issued_at": now - timedelta(seconds=200), "expires_at": now - timedelta(seconds=100)}


def test_owner_unlock_gives_one_pulse_and_an_ok_ack(online_box, api, mqtt, board, hil_config):
    slot = next(item for item in api.box(online_box["id"])["slots"] if item["slotNumber"] == hil_config.slot)
    assert slot["doorState"] != "OPEN", "the backend sees the door open, close it before the test"
    mark = mqtt.buffer.mark()
    log_mark = board.log.mark()

    command = api.remote_unlock(online_box["id"], hil_config.slot, UNLOCK_REASON)

    ack = _ack_for(mqtt, command["id"], mark)
    assert ack.status == "OK", f"unlock refused by the box: {ack.reason}"
    board.log.wait_for(r"^UNLOCK command: ok$", 5, since=log_mark, tag="app")
    board.log.wait_for(PULSE, 5, since=log_mark, tag="app", what="the lock pulse")
    wait_until(lambda: (api.command(online_box["id"], command["id"]) or {}).get("status") == "ACKED",
               COMMAND_ACK_S, "the command ACKED in the backend")
    #nobody opens the door, so the fsm locks again after its door timeout
    board.log.wait_for(r"^state WAITING_DOOR_OPEN -> LOCKED$", unlock_cycle_timeout(), since=log_mark, tag="app",
                       what="the fsm locked again without a door event")
    pulses = board.log.find_all(PULSE, since=log_mark, tag="app")
    assert len(pulses) == 1, f"expected one pulse, saw {len(pulses)}"


def test_expired_unlock_is_refused_without_pulse(online_box, mqtt, board, hil_config):
    _, ack, log_mark = _send(mqtt, board, "UNLOCK", slot=hil_config.slot, phase="ARRIVAL", **_expired_window())
    assert (ack.status, ack.reason) == ("REJECTED", "expired")
    assert_no_pulse(board, log_mark)


def test_unlock_for_another_slot_is_refused_without_pulse(online_box, mqtt, board, hil_config):
    _, ack, log_mark = _send(mqtt, board, "UNLOCK", slot=hil_config.slot + 1, source="OWNER", **_valid_window())
    assert (ack.status, ack.reason) == ("REJECTED", "wrong_slot")
    assert_no_pulse(board, log_mark)


def test_unsupported_command_is_refused(online_box, mqtt, board, hil_config):
    _, ack, log_mark = _send(mqtt, board, "CAPTURE", slot=hil_config.slot, **_valid_window())
    assert (ack.status, ack.reason) == ("REJECTED", "unsupported")
    assert_no_pulse(board, log_mark)


def test_unlock_with_a_broken_slot_is_refused_as_invalid(online_box, mqtt, board):
    _, ack, log_mark = _send(mqtt, board, "UNLOCK", slot="one", source="OWNER", **_valid_window())
    assert (ack.status, ack.reason) == ("REJECTED", "invalid")
    assert_no_pulse(board, log_mark)


def test_deny_while_locked_changes_nothing(online_box, mqtt, board, hil_config):
    #a DENY counts only while the box waits for an answer, here nobody typed a code
    _, ack, log_mark = _send(mqtt, board, "DENY", slot=hil_config.slot, reason="DENIED", **_valid_window())
    assert ack.status == "OK"
    assert_no_pulse(board, log_mark)
    board.log.assert_absent(r"^state ", since=log_mark, tag="app", what="the fsm changed state on a DENY")


def test_refused_unlock_stays_refused_after_a_reboot(online_box, mqtt, board, api, hil_config):
    command_id, ack, _ = _send(mqtt, board, "UNLOCK", slot=hil_config.slot, source="OWNER", **_expired_window())
    assert (ack.status, ack.reason) == ("REJECTED", "expired")

    mark = board.reboot()
    wait_boot(board, mark)
    wait_online_after_boot(board, api, online_box["id"], mark)

    #same id, now with a valid window: the box must answer from its saved history, never pulse
    _, payload = messages.build_command("UNLOCK", command_id=command_id, slot=hil_config.slot, source="OWNER",
                                        **_valid_window())
    mqtt_mark = mqtt.buffer.mark()
    log_mark = board.log.mark()
    mqtt.publish_command(payload)
    repeated = _ack_for(mqtt, command_id, mqtt_mark)
    assert (repeated.status, repeated.reason) == ("REJECTED", "expired")
    assert_no_pulse(board, log_mark)
