"""settings from environment variables, and the guard for the development stack"""

import pytest

from hil_tools.config import ConfigError, load_config, missing_variables

SECRET = "not-a-real-password-1"


def env(**changes):
    values = {
        "HIL_SERIAL_PORT": "COM5",
        "HIL_DEVICE_ID": "hil-box-01",
        "HIL_BACKEND_URL": "http://127.0.0.1:8090/",
        "HIL_OWNER_EMAIL": "demo@smartkey.local",
        "HIL_OWNER_PASSWORD": SECRET,
    }
    values.update(changes)
    return {name: value for name, value in values.items() if value is not None}


def test_defaults_of_the_test_stack():
    config = load_config(env())
    assert (config.serial_baud, config.slot, config.broker_host, config.broker_port) == (115200, 1, "127.0.0.1", 1884)
    assert (config.proxy_bind, config.proxy_port, config.pbkdf2_max_us) == ("0.0.0.0", 1885, 45000)
    assert config.backend_url == "http://127.0.0.1:8090"
    assert config.broker_user is None and config.expect_clock is None


def test_the_password_never_shows_in_the_text_of_the_config():
    config = load_config(env())
    assert SECRET not in repr(config) and SECRET not in str(config)


def test_missing_variables_are_named():
    names = missing_variables(env(HIL_SERIAL_PORT=None, HIL_OWNER_PASSWORD="  "))
    assert names == ["HIL_SERIAL_PORT", "HIL_OWNER_PASSWORD"]
    with pytest.raises(ConfigError, match="HIL_SERIAL_PORT, HIL_OWNER_PASSWORD"):
        load_config(env(HIL_SERIAL_PORT=None, HIL_OWNER_PASSWORD=""))


@pytest.mark.parametrize("changes, message", [
    ({"HIL_DEVICE_ID": "box/1"}, "HIL_DEVICE_ID"),
    ({"HIL_BACKEND_URL": "127.0.0.1:8090"}, "HIL_BACKEND_URL"),
    ({"HIL_SLOT": "zero"}, "HIL_SLOT"),
    ({"HIL_SLOT": "0"}, "HIL_SLOT"),
    ({"HIL_BROKER_PORT": "70000"}, "HIL_BROKER_PORT"),
    ({"HIL_PROXY_PORT": "1884"}, "HIL_PROXY_PORT"),
    ({"HIL_EXPECT_CLOCK": "gps"}, "HIL_EXPECT_CLOCK"),
])
def test_wrong_values_are_refused(changes, message):
    with pytest.raises(ConfigError, match=message):
        load_config(env(**changes))


def test_the_development_backend_is_refused():
    with pytest.raises(ConfigError, match="development backend"):
        load_config(env(HIL_BACKEND_URL="http://localhost:8080"))


def test_the_development_broker_is_refused():
    with pytest.raises(ConfigError, match="development broker"):
        load_config(env(HIL_BROKER_PORT="1883"))


def test_the_guard_can_be_switched_off_on_purpose():
    config = load_config(env(HIL_BACKEND_URL="http://localhost:8080", HIL_BROKER_PORT="1883", HIL_ALLOW_DEV_STACK="1"))
    assert config.broker_port == 1883


def test_optional_values():
    config = load_config(env(HIL_SLOT="2", HIL_EXPECT_CLOCK="backend", HIL_BROKER_USER="hil", HIL_PBKDF2_MAX_US="50000"))
    assert (config.slot, config.expect_clock, config.broker_user, config.pbkdf2_max_us) == (2, "backend", "hil", 50000)


def test_the_staff_card_uid_is_normalized_and_hidden():
    config = load_config(env(HIL_STAFF_CARD_UID="de:ad-be ef"))
    assert config.staff_card_uid.reveal() == "DEADBEEF"
    assert "DEADBEEF" not in repr(config) and "de:ad" not in str(config)
    assert load_config(env()).staff_card_uid is None


def test_a_bad_staff_card_uid_is_refused_without_repeating_it():
    with pytest.raises(ConfigError) as failure:
        load_config(env(HIL_STAFF_CARD_UID="XYZ123"))
    assert "XYZ123" not in str(failure.value) and "8 to 20 hexadecimal" in str(failure.value)
