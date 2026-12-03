"""settings of a hardware test run, read only from environment variables"""

import re
from dataclasses import dataclass
from urllib.parse import urlparse

from .secret import Secret

DEVICE_ID_PATTERN = re.compile(r"^[A-Za-z0-9_-]{1,64}$")
#same rule as the backend (CardUidHasher): 4 to 10 bytes in hex, separators ignored
CARD_UID_SEPARATORS = re.compile(r"[\s:\-]")
CARD_UID_PATTERN = re.compile(r"^(?:[0-9A-F]{2}){4,10}$")

#ports of the development stack (docker-compose.yml of the backend, mvn spring-boot:run)
DEV_BACKEND_PORT = 8080
DEV_BROKER_PORT = 1883

REQUIRED = (
    "HIL_SERIAL_PORT",
    "HIL_DEVICE_ID",
    "HIL_BACKEND_URL",
    "HIL_OWNER_EMAIL",
    "HIL_OWNER_PASSWORD",
)


class ConfigError(Exception):
    pass


@dataclass(frozen=True)
class HilConfig:
    serial_port: str
    serial_baud: int
    device_id: str
    slot: int
    backend_url: str
    owner_email: str
    owner_password: str
    broker_host: str
    broker_port: int
    broker_user: str | None
    broker_password: str | None
    proxy_bind: str
    proxy_port: int
    pbkdf2_max_us: int
    expect_clock: str | None
    staff_card_uid: Secret | None = None

    def __repr__(self):
        #never print the passwords, pytest shows fixtures in some error reports
        return (f"HilConfig(serial_port={self.serial_port!r}, device_id={self.device_id!r}, slot={self.slot}, "
                f"backend_url={self.backend_url!r}, broker={self.broker_host}:{self.broker_port}, "
                f"proxy={self.proxy_bind}:{self.proxy_port})")

    __str__ = __repr__


def missing_variables(env):
    return [name for name in REQUIRED if not env.get(name, "").strip()]


def _int(env, name, default, low, high):
    raw = env.get(name, "").strip()
    if not raw:
        return default
    try:
        value = int(raw)
    except ValueError:
        raise ConfigError(f"{name} must be an integer") from None
    if not low <= value <= high:
        raise ConfigError(f"{name} must be between {low} and {high}")
    return value


def _optional(env, name):
    value = env.get(name, "").strip()
    return value or None


def _check_not_dev_stack(backend_url, broker_port, env):
    #the development containers must never receive test data
    if env.get("HIL_ALLOW_DEV_STACK", "").strip() == "1":
        return
    port = urlparse(backend_url).port
    if port == DEV_BACKEND_PORT:
        raise ConfigError(f"HIL_BACKEND_URL uses port {DEV_BACKEND_PORT}, the development backend; "
                          "start the test stack (tests/hil/stack/hil-stack.ps1 up) and use its url")
    if broker_port == DEV_BROKER_PORT:
        raise ConfigError(f"HIL_BROKER_PORT is {DEV_BROKER_PORT}, the development broker; "
                          "use the broker of the test stack")


def _card_uid(env):
    """the uid of a staff card for the card tests; the error never repeats the value"""
    raw = env.get("HIL_STAFF_CARD_UID", "")
    if not raw.strip():
        return None
    uid = CARD_UID_SEPARATORS.sub("", raw).upper()
    if not CARD_UID_PATTERN.match(uid):
        raise ConfigError("HIL_STAFF_CARD_UID must have 8 to 20 hexadecimal characters")
    return Secret(uid)


def load_config(env):
    missing = missing_variables(env)
    if missing:
        raise ConfigError("missing environment variables: " + ", ".join(missing) + " (see tests/hil/README.md)")

    device_id = env["HIL_DEVICE_ID"].strip()
    if not DEVICE_ID_PATTERN.match(device_id):
        raise ConfigError("HIL_DEVICE_ID may have only letters, digits, - and _, at most 64")

    backend_url = env["HIL_BACKEND_URL"].strip().rstrip("/")
    parsed = urlparse(backend_url)
    if parsed.scheme not in ("http", "https") or not parsed.hostname:
        raise ConfigError("HIL_BACKEND_URL must look like http://127.0.0.1:8090")

    broker_port = _int(env, "HIL_BROKER_PORT", 1884, 1, 65535)
    proxy_port = _int(env, "HIL_PROXY_PORT", 1885, 1, 65535)
    if proxy_port == broker_port:
        raise ConfigError("HIL_PROXY_PORT must differ from HIL_BROKER_PORT")
    _check_not_dev_stack(backend_url, broker_port, env)

    expect_clock = _optional(env, "HIL_EXPECT_CLOCK")
    if expect_clock not in (None, "sntp", "backend"):
        raise ConfigError("HIL_EXPECT_CLOCK must be sntp or backend")

    return HilConfig(
        serial_port=env["HIL_SERIAL_PORT"].strip(),
        serial_baud=_int(env, "HIL_SERIAL_BAUD", 115200, 1200, 2000000),
        device_id=device_id,
        slot=_int(env, "HIL_SLOT", 1, 1, 64),
        backend_url=backend_url,
        owner_email=env["HIL_OWNER_EMAIL"].strip(),
        owner_password=env["HIL_OWNER_PASSWORD"],
        broker_host=env.get("HIL_BROKER_HOST", "").strip() or "127.0.0.1",
        broker_port=broker_port,
        broker_user=_optional(env, "HIL_BROKER_USER"),
        broker_password=_optional(env, "HIL_BROKER_PASSWORD"),
        proxy_bind=env.get("HIL_PROXY_BIND", "").strip() or "0.0.0.0",
        proxy_port=proxy_port,
        pbkdf2_max_us=_int(env, "HIL_PBKDF2_MAX_US", 45000, 1000, 1000000),
        expect_clock=expect_clock,
        staff_card_uid=_card_uid(env),
    )
