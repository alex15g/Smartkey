"""the offline code list: a new backup code reaches the box through SYNC_CODES and survives a reboot

the pin of the code is dropped by the api client, so checking a typed code stays a manual test
"""

import pytest

from hil_tools import serial_log
from hil_tools.box_flow import wait_boot, wait_online_after_boot
from hil_tools.waiting import COMMAND_ACK_S, wait_until

pytestmark = pytest.mark.hil_auto

SYNC_S = COMMAND_ACK_S + 15


def _wait_saved_list(board, mark):
    line = board.log.wait_for(serial_log.SAVED_CODE_LIST, SYNC_S, since=mark, tag="app",
                              what="the code list saved by the box")
    version, count = serial_log.matches(line, serial_log.SAVED_CODE_LIST).groups()
    return int(version), int(count)


def _sync_acked(api, box_id, mqtt, mark):
    """the SYNC_CODES sent after the mark is ACKED in the backend and the box sent ack OK"""
    command = mqtt.buffer.wait_for("commands", lambda c: c.type == "SYNC_CODES", timeout=SYNC_S, since=mark,
                                   what="SYNC_CODES from the backend").value
    ack = mqtt.buffer.wait_for("acks", lambda a: a.command_id == command.command_id, timeout=SYNC_S, since=mark,
                               what="the ack of SYNC_CODES").value
    assert ack.status == "OK", f"SYNC_CODES refused by the box: {ack.reason}"
    wait_until(lambda: (api.command(box_id, command.command_id) or {}).get("status") == "ACKED", SYNC_S,
               "SYNC_CODES ACKED in the backend")


@pytest.fixture
def synced_code(online_box, api, mqtt, board, hil_config):
    """one test backup code on the box; revoked afterwards, and the box gets the list without it"""
    mqtt_mark = mqtt.buffer.mark()
    log_mark = board.log.mark()
    code = api.create_backup_code(online_box["id"], hil_config.slot)
    _sync_acked(api, online_box["id"], mqtt, mqtt_mark)
    version, count = _wait_saved_list(board, log_mark)
    yield {"code": code, "version": version, "count": count}
    log_mark = board.log.mark()
    if api.revoke_test_codes(online_box["id"]):
        _wait_saved_list(board, log_mark)


def test_new_backup_code_reaches_the_box(synced_code, api, online_box):
    assert synced_code["count"] >= 1
    code_id = synced_code["code"]["id"]
    wait_until(lambda: any(c["id"] == code_id and c["synced"] for c in api.backup_codes(online_box["id"])),
               SYNC_S, "the backend marking the code as synced")


def test_code_list_survives_a_reboot(synced_code, board, api, online_box):
    mark = board.reboot()
    wait_boot(board, mark)
    line = board.log.wait_for(serial_log.BOOT_CODE_LIST, 10, since=mark, tag="app", what="the code list at boot")
    stored = tuple(int(value) for value in serial_log.matches(line, serial_log.BOOT_CODE_LIST).groups())
    assert stored == (synced_code["version"], synced_code["count"])
    wait_online_after_boot(board, api, online_box["id"], mark)


def test_revoked_code_leaves_the_box(synced_code, api, mqtt, board, online_box):
    mqtt_mark = mqtt.buffer.mark()
    log_mark = board.log.mark()
    api.revoke_backup_code(online_box["id"], synced_code["code"]["id"])
    _sync_acked(api, online_box["id"], mqtt, mqtt_mark)
    version, count = _wait_saved_list(board, log_mark)
    assert version > synced_code["version"]
    assert count == synced_code["count"] - 1
