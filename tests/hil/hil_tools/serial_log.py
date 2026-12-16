"""parsing of the esp-idf serial log of the box, without any hardware"""

import re
import threading
from dataclasses import dataclass

from .waiting import HilTimeout, wait_until

ANSI = re.compile(r"\x1b\[[0-9;]*m")
#"I (1234) app: event DOOR_OPENED", the time is the uptime in ms (rtos) or a clock time (system)
LOG_LINE = re.compile(r"^([EWIDV]) \(([\d:.]+)\) ([^:\s][^:]*): (.*)$")

#crash and reset markers printed by esp-idf itself, never expected during a test
PANIC_MARKERS = (
    "Guru Meditation Error",
    "abort() was called",
    "Backtrace:",
    "Task watchdog got triggered",
    "assert failed",
    "Brownout detector was triggered",
    "stack overflow",
)

#lines of the console command show; a password is printed only as set / not set
#the backup network lines start with "backup "
_SHOW_FIELD = re.compile(r"^((?:backup )?(?:wifi|mqtt)) (ssid|password|host|port|user):")
#the echo of a typed wifi, wifi2 or mqtt command, its values are access details
_TYPED_COMMAND = re.compile(r"^(wifi2?|mqtt)\s+\S")


@dataclass(frozen=True)
class LogLine:
    index: int
    text: str
    level: str | None = None
    uptime: str | None = None
    tag: str | None = None
    message: str | None = None

    @property
    def is_log(self):
        return self.level is not None

    @property
    def body(self):
        """the message of a log line, the whole text of any other line"""
        return self.message if self.is_log else self.text


def redact(text):
    """hides network and broker access details that the console may print"""
    stripped = text.strip()
    match = _SHOW_FIELD.match(stripped)
    if match:
        if match.group(2) == "password":
            return text
        return f"{match.group(1)} {match.group(2)}: <hidden>"
    match = _TYPED_COMMAND.match(stripped)
    if match:
        return f"{match.group(1)} <hidden>"
    return text


def clean(raw):
    """decodes a raw serial line, drops colours and line ends, hides access details"""
    if isinstance(raw, bytes):
        raw = raw.decode("utf-8", errors="replace")
    return redact(ANSI.sub("", raw).rstrip("\r\n"))


def parse_line(text, index=0):
    match = LOG_LINE.match(text)
    if not match:
        return LogLine(index=index, text=text)
    level, uptime, tag, message = match.groups()
    return LogLine(index=index, text=text, level=level, uptime=uptime, tag=tag.strip(), message=message)


def is_panic(line):
    return any(marker in line.text for marker in PANIC_MARKERS)


def _compile(pattern):
    return pattern if isinstance(pattern, re.Pattern) else re.compile(pattern)


def matches(line, pattern, tag=None):
    if tag is not None and line.tag != tag:
        return None
    return _compile(pattern).search(line.body)


class LogBuffer:
    """all lines of a run, filled by the serial reader thread and searched by the tests"""

    def __init__(self):
        self._lines = []
        self._lock = threading.Lock()

    def append(self, raw):
        text = clean(raw)
        with self._lock:
            line = parse_line(text, len(self._lines))
            self._lines.append(line)
        return line

    def mark(self):
        """the index of the next line, tests search only after their own mark"""
        with self._lock:
            return len(self._lines)

    def lines(self, since=0):
        with self._lock:
            return list(self._lines[since:])

    def find(self, pattern, since=0, tag=None):
        for line in self.lines(since):
            if matches(line, pattern, tag):
                return line
        return None

    def find_all(self, pattern, since=0, tag=None):
        return [line for line in self.lines(since) if matches(line, pattern, tag)]

    def panics(self, since=0):
        return [line for line in self.lines(since) if is_panic(line)]

    def tail(self, count=15, since=0):
        return [line.text for line in self.lines(since)[-count:]]

    def wait_for(self, pattern, timeout, since=0, tag=None, what=None, **wait_options):
        description = what or f"serial line matching {_compile(pattern).pattern!r}"

        def detail():
            shown = "\n    ".join(self.tail(10, since)) or "(no line since the mark)"
            return f"last serial lines:\n    {shown}"

        return wait_until(lambda: self.find(pattern, since, tag), timeout, description, detail=detail,
                          **wait_options)

    def assert_absent(self, pattern, since=0, tag=None, what=None):
        line = self.find(pattern, since, tag)
        if line is not None:
            raise HilTimeout(f"{what or 'unexpected serial line'}: {line.text}")


#patterns of the firmware log lines the tests rely on (firmware/src/main.c, components/net, components/config_store)
STARTED = re.compile(r"^smartkey firmware (\S+) started, state LOCKED, mode DEGRADED$")
RESET_REASON = re.compile(r"^reset reason (\w+) \((-?\d+)\)$")
PBKDF2_COST = re.compile(r"^pbkdf2 variant (\d+): (\d+) us per 1000 iterations, time limit (\d+) ms$")
BOOT_CODE_LIST = re.compile(r"^offline code list version (-?\d+), (\d+) codes for this slot$")
SAVED_CODE_LIST = re.compile(r"^code list version (-?\d+) saved, (\d+) codes for this slot$")
JOURNAL_AT_BOOT = re.compile(r"^(\d+) events waiting, (\d+) used offline codes, next seq (\d+)$")
DROPPED_AT_BOOT = re.compile(r"^(\d+) events of the previous boot had no time and were dropped$")
CLOCK_SOURCE = re.compile(r"^clock source (sntp|backend)")
BACKEND_TIME_REFUSED = re.compile(r"^backend time refused: (.+)$")
MODE_CHANGE = re.compile(r"^mode (ONLINE|DEGRADED) -> (ONLINE|DEGRADED)$")
STATE_CHANGE = re.compile(r"^state (\w+) -> (\w+)$")
COMMAND_RESULT = re.compile(r"^(UNLOCK|DENY|unsupported|invalid|SYNC_CODES|TIME) command: (\S+)$")
CONFIG_INCOMPLETE = re.compile(r"^configuration incomplete, network off")
#lines used by the tests with a person at the box
PULSE_ON = re.compile(r"^lock pulse on, (\d+) ms$")
PULSE_OFF = re.compile(r"^lock pulse off$")
SCREEN = re.compile(r"^screen (\w+) \(")
EVENT = re.compile(r"^event (\w+)$")
CODE_SUBMITTED = re.compile(r"^code submitted, (\d+) digits$")
CARD_SUBMITTED = re.compile(r"^card submitted, uid of (\d+) bytes$")
OFFLINE_RESULT = re.compile(r"^offline code (accepted|refused)$")
JOURNAL_SAVED = re.compile(r"^event seq (\d+) (saved|kept in ram only)$")
JOURNAL_FULL = re.compile(r"^journal full, (\d+) events dropped so far$")
EVENTS_LOST = re.compile(r"^(\d+) events were lost \(full journal or no time at a reboot\), reported to the backend$")


def _first(lines, pattern, tag=None):
    for line in lines:
        match = matches(line, pattern, tag)
        if match:
            return match
    return None


def boot_summary(lines):
    """the facts of one boot that the tests check, from the lines after the reset"""
    started = _first(lines, STARTED, "app")
    reset = _first(lines, RESET_REASON, "app")
    cost = _first(lines, PBKDF2_COST, "offline")
    codes = _first(lines, BOOT_CODE_LIST, "app")
    journal = _first(lines, JOURNAL_AT_BOOT, "journal")
    dropped = _first(lines, DROPPED_AT_BOOT, "journal")
    clock = _first(lines, CLOCK_SOURCE, "clock")
    return {
        "firmware": started.group(1) if started else None,
        "reset_reason": reset.group(1) if reset else None,
        "pbkdf2_us_per_1000": int(cost.group(2)) if cost else None,
        "code_list": (int(codes.group(1)), int(codes.group(2))) if codes else None,
        "journal_waiting": int(journal.group(1)) if journal else None,
        "journal_used_codes": int(journal.group(2)) if journal else None,
        "dropped_at_boot": int(dropped.group(1)) if dropped else 0,
        "clock_source": clock.group(1) if clock else None,
        "modes": [m.groups() for m in (matches(line, MODE_CHANGE, "net") for line in lines) if m],
        "config_incomplete": _first(lines, CONFIG_INCOMPLETE, "app") is not None,
        "panics": [line.text for line in lines if is_panic(line)],
    }


def state_changes(lines):
    return [m.groups() for m in (matches(line, STATE_CHANGE, "app") for line in lines) if m]


def command_results(lines):
    return [m.groups() for m in (matches(line, COMMAND_RESULT, "app") for line in lines) if m]
