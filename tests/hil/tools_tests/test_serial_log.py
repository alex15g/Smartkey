"""serial log parsing on recorded-style logs, without the board"""

from pathlib import Path

import pytest

from hil_tools import serial_log
from hil_tools.serial_log import LogBuffer, boot_summary, clean, parse_line
from hil_tools.waiting import HilTimeout

SAMPLES = Path(__file__).parent.parent / "samples"


def load(name):
    buffer = LogBuffer()
    for raw in (SAMPLES / name).read_bytes().splitlines():
        buffer.append(raw)
    return buffer


def test_parses_an_esp_idf_line():
    line = parse_line("I (5160) net: mode DEGRADED -> ONLINE", 4)
    assert (line.level, line.uptime, line.tag, line.message, line.index) == ("I", "5160", "net",
                                                                             "mode DEGRADED -> ONLINE", 4)
    assert line.is_log


def test_parses_warnings_errors_and_a_clock_timestamp():
    assert parse_line("W (60123) mqtt: disconnected").level == "W"
    assert parse_line("E (1) journal: journal not saved: ESP_ERR_NVS_NOT_ENOUGH_SPACE").tag == "journal"
    line = parse_line("I (10:00:01.250) app: event DOOR_OPENED")
    assert (line.uptime, line.message) == ("10:00:01.250", "event DOOR_OPENED")


def test_other_lines_keep_their_text():
    line = parse_line("rst:0x1 (POWERON_RESET),boot:0x13 (SPI_FAST_FLASH_BOOT)")
    assert not line.is_log
    assert line.body.startswith("rst:0x1")


def test_colours_and_line_ends_are_removed():
    assert clean(b"\x1b[0;32mI (5) app: door closed, key present\x1b[0m\r\n") == "I (5) app: door closed, key present"


def test_invalid_utf8_does_not_break_the_reader():
    assert clean(b"I (5) app: \xff\xfe broken\r\n").startswith("I (5) app: ")


@pytest.mark.parametrize("raw, shown", [
    ("wifi ssid: example-ssid", "wifi ssid: <hidden>"),
    ("mqtt host: 192.0.2.10", "mqtt host: <hidden>"),
    ("mqtt user: someone", "mqtt user: <hidden>"),
    ("mqtt port: 1885", "mqtt port: <hidden>"),
    ('wifi "my net" ********', "wifi <hidden>"),
    ("mqtt 192.0.2.10 1885 user ****", "mqtt <hidden>"),
    ("device id: hil-box-01", "device id: hil-box-01"),
    ("wifi password: set", "wifi password: set"),
    ("I (2950) wifi: connected", "I (2950) wifi: connected"),
    ("backup wifi ssid: example-hotspot", "backup wifi ssid: <hidden>"),
    ("backup mqtt host: example-laptop.local", "backup mqtt host: <hidden>"),
    ("backup wifi password: set", "backup wifi password: set"),
    ('wifi2 "example hotspot" ******** example-laptop.local', "wifi2 <hidden>"),
    ("wifi2 clear", "wifi2 <hidden>"),
    ("I (3100) wifi: connected to the backup network", "I (3100) wifi: connected to the backup network"),
])
def test_access_details_of_the_console_are_hidden(raw, shown):
    assert clean(raw) == shown


def test_sample_log_never_keeps_the_access_details():
    texts = [line.text for line in load("link_lost_and_reboot.log").lines()]
    assert not any("example-ssid" in text or "192.0.2.10" in text for text in texts)


def test_boot_summary_of_an_online_boot():
    summary = boot_summary(load("boot_online.log").lines())
    assert summary == {
        "firmware": "0.2.0",
        "reset_reason": "POWERON",
        "pbkdf2_us_per_1000": 33012,
        "code_list": (7, 1),
        "journal_waiting": 0,
        "journal_used_codes": 0,
        "dropped_at_boot": 0,
        "clock_source": "sntp",
        "modes": [("DEGRADED", "ONLINE")],
        "config_incomplete": False,
        "panics": [],
    }


def test_boot_summary_after_a_reboot_while_offline():
    buffer = load("link_lost_and_reboot.log")
    reboot = buffer.find(r"^rebooting$").index
    summary = boot_summary(buffer.lines(reboot))
    assert summary["reset_reason"] == "SW"
    assert summary["journal_waiting"] == 1
    assert summary["clock_source"] == "backend"
    assert summary["modes"] == [("DEGRADED", "ONLINE")]


def test_boot_summary_sees_a_crash_and_an_empty_configuration():
    lines = [parse_line(text, i) for i, text in enumerate([
        "W (420) app: configuration incomplete, network off, type help in the serial console",
        "Guru Meditation Error: Core  1 panic'ed (LoadProhibited). Exception was unhandled.",
        "Backtrace: 0x400d1234:0x3ffb0000",
    ])]
    summary = boot_summary(lines)
    assert summary["config_incomplete"]
    assert len(summary["panics"]) == 2
    assert summary["firmware"] is None and summary["clock_source"] is None


def test_mode_lines_of_another_tag_are_not_mode_changes():
    lines = [parse_line("I (1) app: mode DEGRADED -> ONLINE", 0)]
    assert boot_summary(lines)["modes"] == []


def test_the_sync_line_is_not_the_boot_line():
    buffer = load("unlock_cycle.log")
    assert buffer.find(serial_log.BOOT_CODE_LIST, tag="app") is None
    saved = serial_log.matches(buffer.find(serial_log.SAVED_CODE_LIST, tag="app"), serial_log.SAVED_CODE_LIST)
    assert saved.groups() == ("8", "2")


def test_state_changes_and_command_results():
    lines = load("unlock_cycle.log").lines()
    assert serial_log.state_changes(lines) == [("LOCKED", "UNLOCKING"), ("UNLOCKING", "WAITING_DOOR_OPEN"),
                                               ("WAITING_DOOR_OPEN", "LOCKED")]
    assert serial_log.command_results(lines) == [("UNLOCK", "ok"), ("UNLOCK", "expired"), ("DENY", "ok"),
                                                 ("unsupported", "unsupported"), ("SYNC_CODES", "ok")]


def test_marks_limit_the_search():
    buffer = load("boot_online.log")
    mark = buffer.mark()
    assert buffer.find(serial_log.STARTED) is not None
    assert buffer.find(serial_log.STARTED, since=mark) is None
    buffer.append("I (9000) app: smartkey firmware 0.2.1 started, state LOCKED, mode DEGRADED")
    assert buffer.find(serial_log.STARTED, since=mark).message.startswith("smartkey firmware 0.2.1")


def test_wait_for_returns_a_line_that_arrives_later():
    buffer = LogBuffer()
    ticks = iter(range(100))

    def sleep(_):
        if next(ticks) == 2:
            buffer.append("I (1) net: mode DEGRADED -> ONLINE")

    line = buffer.wait_for(serial_log.MODE_CHANGE, 10, tag="net", clock=lambda: 0, sleep=sleep)
    assert line.tag == "net"


def test_wait_for_timeout_names_the_wait_and_shows_the_last_lines():
    buffer = load("boot_online.log")
    now = [0.0]

    def sleep(seconds):
        now[0] += seconds

    with pytest.raises(HilTimeout) as failure:
        buffer.wait_for(r"^mode ONLINE -> DEGRADED$", 5, tag="net", what="mode DEGRADED", clock=lambda: now[0],
                        sleep=sleep)
    text = str(failure.value)
    assert "mode DEGRADED did not happen within 5 s" in text
    assert "journal: event seq 41 saved" in text


def test_assert_absent_reports_the_line():
    buffer = load("unlock_cycle.log")
    with pytest.raises(HilTimeout, match="the lock pulsed: I \\(70001\\) app: state LOCKED -> UNLOCKING"):
        buffer.assert_absent(r"-> UNLOCKING$", tag="app", what="the lock pulsed")
    buffer.assert_absent(r"-> LOCKOUT$", tag="app")


def test_lines_of_the_tests_with_a_person():
    lines = [parse_line(text) for text in (
        "I (1000) app: lock pulse on, 1000 ms",
        "I (2010) app: lock pulse off",
        "I (2020) app: screen LOCKED_OUT (0/6)",
        "I (2030) app: event KEY_RETURNED",
        "I (2040) app: code submitted, 8 digits",
        "I (2050) app: card submitted, uid of 4 bytes",
        "I (2060) app: offline code accepted",
        "I (2070) journal: event seq 41 saved",
        "W (2080) journal: journal full, 3 events dropped so far",
        "W (2090) net: 3 events were lost (full journal or no time at a reboot), reported to the backend",
    )]
    patterns = [(serial_log.PULSE_ON, "app", "1000"), (serial_log.PULSE_OFF, "app", None),
                (serial_log.SCREEN, "app", "LOCKED_OUT"), (serial_log.EVENT, "app", "KEY_RETURNED"),
                (serial_log.CODE_SUBMITTED, "app", "8"), (serial_log.CARD_SUBMITTED, "app", "4"),
                (serial_log.OFFLINE_RESULT, "app", "accepted"), (serial_log.JOURNAL_SAVED, "journal", "41"),
                (serial_log.JOURNAL_FULL, "journal", "3"), (serial_log.EVENTS_LOST, "net", "3")]
    for line, (pattern, tag, group) in zip(lines, patterns):
        match = serial_log.matches(line, pattern, tag)
        assert match, line.text
        if group is not None:
            assert match.group(1) == group
    assert serial_log.matches(lines[0], serial_log.PULSE_ON, "net") is None
