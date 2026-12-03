"""fixtures of the hardware tests; the tool tests in tools_tests use none of them"""

import os
from datetime import datetime
from pathlib import Path

import pytest

from hil_tools.box_flow import wait_locked, wait_ready
from hil_tools.config import ConfigError, load_config
from hil_tools.waiting import ONLINE_AFTER_BOOT_S, reconnect_timeout, unlock_cycle_timeout

LOG_DIR = Path(__file__).parent / "logs"
READY_TIMEOUT_S = ONLINE_AFTER_BOOT_S + reconnect_timeout()


@pytest.fixture(scope="session")
def hil_config():
    try:
        return load_config(os.environ)
    except ConfigError as err:
        pytest.fail(f"hardware test setup: {err}", pytrace=False)


@pytest.fixture(scope="session")
def proxy(hil_config):
    from hil_tools.broker_proxy import BrokerProxy

    relay = BrokerProxy(hil_config.proxy_bind, hil_config.proxy_port, hil_config.broker_host,
                        hil_config.broker_port).start()
    yield relay
    relay.stop()


@pytest.fixture(scope="session")
def board(hil_config, proxy):
    from hil_tools.board import Board

    LOG_DIR.mkdir(exist_ok=True)
    stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
    device = Board(hil_config.serial_port, hil_config.serial_baud, LOG_DIR / f"serial-{stamp}.log").open()
    yield device
    device.close()


@pytest.fixture(scope="session")
def mqtt(hil_config):
    from hil_tools.mqtt_observer import MqttObserver

    observer = MqttObserver(hil_config.broker_host, hil_config.broker_port, hil_config.device_id,
                            hil_config.broker_user, hil_config.broker_password).start()
    yield observer
    observer.stop()


@pytest.fixture(scope="session")
def api(hil_config):
    from hil_tools.backend_api import BackendApi

    return BackendApi(hil_config.backend_url, hil_config.owner_email, hil_config.owner_password).login()


@pytest.fixture(scope="session")
def test_box(api, hil_config):
    box = api.provision_box(hil_config.device_id, hil_config.slot)
    #codes left by an interrupted run would count toward the limit of the slot
    api.revoke_test_codes(box["id"])
    return box


@pytest.fixture
def online_box(proxy, board, mqtt, api, test_box):
    """the box is online and locked before the test, and again after it"""
    proxy.restore()
    wait_ready(api, test_box["id"], READY_TIMEOUT_S)
    wait_locked(board, unlock_cycle_timeout())
    mark = board.log.mark()
    yield test_box
    proxy.restore()
    panics = board.log.panics(mark)
    wait_ready(api, test_box["id"], READY_TIMEOUT_S)
    wait_locked(board, unlock_cycle_timeout())
    assert not panics, f"the board crashed during the test: {panics[:3]}"
