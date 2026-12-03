"""listens to the box topics on the test broker and keeps the parsed messages

it never subscribes to the scan topic and never keeps the payload of a command, only harmless fields
"""

import threading
import time
import uuid
from dataclasses import dataclass

from . import messages
from .waiting import HilTimeout, wait_until

PARSERS = {
    "acks": messages.parse_ack,
    "events": messages.parse_event,
    "status": messages.parse_status,
    "commands": messages.summarize_command,
}


@dataclass(frozen=True)
class Received:
    index: int
    channel: str
    received_at: float
    retained: bool
    value: object = None
    error: str | None = None


class MessageBuffer:
    def __init__(self, clock=time.monotonic):
        self._items = []
        self._lock = threading.Lock()
        self._clock = clock

    def add(self, channel, payload, retained=False):
        parser = PARSERS.get(channel)
        if parser is None:
            return None
        value, error = None, None
        try:
            value = parser(payload)
        except messages.MessageError as err:
            error = str(err)
        with self._lock:
            item = Received(len(self._items), channel, self._clock(), retained, value, error)
            self._items.append(item)
        return item

    def mark(self):
        with self._lock:
            return len(self._items)

    def items(self, channel=None, since=0, valid_only=True):
        with self._lock:
            chosen = self._items[since:]
        return [item for item in chosen
                if (channel is None or item.channel == channel) and (not valid_only or item.error is None)]

    def invalid(self, since=0):
        with self._lock:
            return [item for item in self._items[since:] if item.error is not None]

    def find(self, channel, predicate=lambda value: True, since=0, include_retained=False):
        for item in self.items(channel, since):
            if (include_retained or not item.retained) and predicate(item.value):
                return item
        return None

    def wait_for(self, channel, predicate=lambda value: True, timeout=10, since=0, what=None,
                 include_retained=False, **wait_options):
        def detail():
            seen = [_describe(item) for item in self.items(channel, since)][-5:]
            broken = [f"{item.channel}: {item.error}" for item in self.invalid(since)][-3:]
            return f"last {channel} messages: {seen or 'none'}" + (f", invalid: {broken}" if broken else "")

        return wait_until(lambda: self.find(channel, predicate, since, include_retained), timeout,
                          what or f"a {channel} message", detail=detail, **wait_options)


def _describe(item):
    value = item.value
    if isinstance(value, messages.Ack):
        return f"ack {value.status} {value.reason or ''}".strip()
    if isinstance(value, messages.Event):
        return f"event {value.type} detail={value.detail} late={value.late}"
    if isinstance(value, messages.Status):
        return f"status online={value.online} mode={value.mode}"
    if isinstance(value, messages.CommandSummary):
        return f"command {value.type}"
    return type(value).__name__


class MqttObserver:
    def __init__(self, host, port, device_id, user=None, password=None):
        #imported here, so the tool tests run without the hardware packages
        import paho.mqtt.client as mqtt

        self.device_id = device_id
        self.buffer = MessageBuffer()
        self._connected = threading.Event()
        self._client = mqtt.Client(callback_api_version=mqtt.CallbackAPIVersion.VERSION2,
                                   client_id=f"hil-observer-{uuid.uuid4().hex[:12]}", clean_session=True)
        if user:
            self._client.username_pw_set(user, password)
        self._client.on_connect = self._on_connect
        self._client.on_disconnect = self._on_disconnect
        self._client.on_message = self._on_message
        self._host = host
        self._port = port

    def _on_connect(self, client, userdata, flags, reason_code, properties):
        if reason_code.is_failure:
            return
        for channel in messages.CHANNELS:
            client.subscribe(messages.topic(self.device_id, channel), qos=1)
        self._connected.set()

    def _on_disconnect(self, client, userdata, flags, reason_code, properties):
        self._connected.clear()

    def _on_message(self, client, userdata, message):
        channel = messages.channel_of(message.topic)
        if channel in PARSERS:
            self.buffer.add(channel, message.payload, bool(message.retain))

    def start(self, timeout=10):
        self._client.connect(self._host, self._port, keepalive=30)
        self._client.loop_start()
        if not self._connected.wait(timeout):
            self.stop()
            raise HilTimeout(f"no connection to the test broker {self._host}:{self._port} within {timeout} s")
        return self

    def stop(self):
        self._client.loop_stop()
        try:
            self._client.disconnect()
        except Exception:
            pass

    def publish_command(self, payload, timeout=5):
        """sends a command as the backend would, for the negative tests"""
        info = self._client.publish(messages.topic(self.device_id, "commands"), payload, qos=1)
        info.wait_for_publish(timeout)
        if not info.is_published():
            raise HilTimeout(f"the broker did not confirm a test command within {timeout} s")
