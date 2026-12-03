"""topics and messages of docs/mqtt-protocol.md, parsed and built without a broker"""

import json
import re
import uuid
from dataclasses import dataclass
from datetime import datetime, timezone

#the scan topic carries guest codes and card uids, the tests never listen to it
CHANNELS = ("commands", "acks", "events", "status")
DEVICE_ID = re.compile(r"^[A-Za-z0-9_-]{1,64}$")
ISO_UTC = re.compile(r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d{1,9})?Z$")
MODES = ("ONLINE", "DEGRADED")
EVENT_TYPES = ("DOOR_OPENED", "DOOR_CLOSED", "KEY_REMOVED", "KEY_RETURNED", "SCAN_REJECTED", "TAMPER",
               "POWER_LOST", "POWER_RESTORED", "BATTERY_LOW", "MODE_CHANGED", "OFFLINE_CODE_USED")
ACK_STATUSES = ("OK", "REJECTED")


class MessageError(ValueError):
    """a message that breaks the contract; the text names the field, never the payload"""


def topic(device_id, channel):
    if channel not in CHANNELS:
        raise ValueError(f"channel {channel!r} is not used by the tests")
    if not DEVICE_ID.match(device_id):
        raise ValueError("device id may have only letters, digits, - and _")
    return f"smartkey/devices/{device_id}/{channel}"


def channel_of(topic_name):
    parts = topic_name.split("/")
    if len(parts) != 4 or parts[0] != "smartkey" or parts[1] != "devices":
        return None
    return parts[3]


def parse_iso(text):
    if not isinstance(text, str) or not ISO_UTC.match(text):
        raise MessageError("time is not iso 8601 utc")
    #python before 3.11 does not read the z suffix or nine fraction digits
    base, _, fraction = text[:-1].partition(".")
    moment = datetime.strptime(base, "%Y-%m-%dT%H:%M:%S").replace(tzinfo=timezone.utc)
    if fraction:
        moment = moment.replace(microsecond=int(fraction[:6].ljust(6, "0")))
    return moment


def format_iso(moment):
    return moment.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def is_uuid(text):
    if not isinstance(text, str):
        return False
    try:
        uuid.UUID(text)
    except ValueError:
        return False
    return len(text) == 36


def load(payload):
    if isinstance(payload, (bytes, bytearray)):
        try:
            payload = payload.decode("utf-8")
        except UnicodeDecodeError:
            raise MessageError("payload is not utf-8") from None
    try:
        data = json.loads(payload)
    except json.JSONDecodeError:
        raise MessageError("payload is not json") from None
    if not isinstance(data, dict):
        raise MessageError("payload is not a json object")
    return data


def _optional_bool(data, name):
    value = data.get(name)
    if value is not None and not isinstance(value, bool):
        raise MessageError(f"{name} is not a boolean")
    return value


def _optional_int(data, name):
    value = data.get(name)
    if value is not None and (not isinstance(value, int) or isinstance(value, bool)):
        raise MessageError(f"{name} is not an integer")
    return value


def _message_id(data):
    if not is_uuid(data.get("messageId")):
        raise MessageError("messageId is not a uuid")
    return data["messageId"]


@dataclass(frozen=True)
class SlotState:
    slot: int
    door_open: bool | None
    key_present: bool | None


@dataclass(frozen=True)
class Status:
    online: bool
    firmware: str | None
    mode: str | None
    at: datetime | None
    slots: tuple | None


@dataclass(frozen=True)
class Event:
    message_id: str
    type: str
    slot: int | None
    occurred_at: datetime
    detail: str | None
    late: bool
    previous_mode: str | None
    dropped_events: int | None


@dataclass(frozen=True)
class Ack:
    message_id: str
    command_id: str
    status: str
    reason: str | None
    at: datetime | None


@dataclass(frozen=True)
class CommandSummary:
    """the parts of a command the tests may keep; a code list is never kept"""
    command_id: str | None
    type: str | None
    slot: int | None
    source: str | None
    epoch_seconds: int | None


def parse_status(payload):
    data = load(payload)
    online = data.get("online")
    if not isinstance(online, bool):
        raise MessageError("online is not a boolean")
    if not online:
        #last will of the broker
        return Status(online=False, firmware=None, mode=None, at=None, slots=None)
    mode = data.get("mode")
    if mode not in MODES:
        raise MessageError("mode is not ONLINE or DEGRADED")
    firmware = data.get("firmware")
    if not isinstance(firmware, str) or not firmware:
        raise MessageError("firmware is missing")
    at = parse_iso(data["at"]) if data.get("at") is not None else None
    slots = None
    if data.get("slots") is not None:
        if at is None:
            raise MessageError("at is required with slots")
        if not isinstance(data["slots"], list):
            raise MessageError("slots is not a list")
        slots = tuple(_parse_slot(item) for item in data["slots"])
    return Status(online=True, firmware=firmware, mode=mode, at=at, slots=slots)


def _parse_slot(item):
    if not isinstance(item, dict):
        raise MessageError("a slot entry is not an object")
    slot = _optional_int(item, "slot")
    if slot is None or slot < 1:
        raise MessageError("slot is not a positive integer")
    return SlotState(slot=slot, door_open=_optional_bool(item, "doorOpen"),
                     key_present=_optional_bool(item, "keyPresent"))


def parse_event(payload):
    data = load(payload)
    message_id = _message_id(data)
    kind = data.get("type")
    if kind not in EVENT_TYPES:
        raise MessageError("type is not a known event")
    slot = _optional_int(data, "slot")
    late = _optional_bool(data, "late")
    previous = data.get("previousMode")
    if previous is not None and previous not in MODES:
        raise MessageError("previousMode is not ONLINE or DEGRADED")
    dropped = _optional_int(data, "droppedEvents")
    if dropped is not None and dropped < 1:
        raise MessageError("droppedEvents is sent only above 0")
    detail = data.get("detail")
    if kind == "MODE_CHANGED" and detail not in MODES:
        raise MessageError("MODE_CHANGED needs detail ONLINE or DEGRADED")
    return Event(message_id=message_id, type=kind, slot=slot, occurred_at=parse_iso(data.get("occurredAt")),
                 detail=detail, late=bool(late), previous_mode=previous, dropped_events=dropped)


def parse_ack(payload):
    data = load(payload)
    message_id = _message_id(data)
    if not is_uuid(data.get("commandId")):
        raise MessageError("commandId is not a uuid")
    status = data.get("status")
    if status not in ACK_STATUSES:
        raise MessageError("status is not OK or REJECTED")
    reason = data.get("reason")
    if status == "OK" and reason is not None:
        raise MessageError("an OK ack has no reason")
    if status == "REJECTED" and not isinstance(reason, str):
        raise MessageError("a REJECTED ack needs a reason")
    at = parse_iso(data["at"]) if data.get("at") is not None else None
    return Ack(message_id=message_id, command_id=data["commandId"], status=status, reason=reason, at=at)


def summarize_command(payload):
    """reads a command from the backend and keeps only harmless fields"""
    data = load(payload)
    epoch = data.get("epochSeconds") if data.get("type") == "TIME" else None
    if isinstance(epoch, bool) or not isinstance(epoch, int):
        epoch = None
    slot = data.get("slot")
    return CommandSummary(
        command_id=data.get("commandId") if isinstance(data.get("commandId"), str) else None,
        type=data.get("type") if isinstance(data.get("type"), str) else None,
        slot=slot if isinstance(slot, int) and not isinstance(slot, bool) else None,
        source=data.get("source") if isinstance(data.get("source"), str) else None,
        epoch_seconds=epoch,
    )


def build_command(kind, command_id=None, slot=None, issued_at=None, expires_at=None, **fields):
    """a command as the backend would send it, for the negative tests; returns the id and the bytes"""
    command_id = command_id or str(uuid.uuid4())
    data = {"commandId": command_id, "type": kind}
    if slot is not None:
        data["slot"] = slot
    if issued_at is not None:
        data["issuedAt"] = issued_at if isinstance(issued_at, str) else format_iso(issued_at)
    if expires_at is not None:
        data["expiresAt"] = expires_at if isinstance(expires_at, str) else format_iso(expires_at)
    data.update(fields)
    return command_id, json.dumps(data, separators=(",", ":")).encode("utf-8")
