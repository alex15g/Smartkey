"""fixtures of the hardware tests; the tool tests in tools_tests use none of them"""

import os
from datetime import datetime, timedelta
from pathlib import Path

import pytest

from hil_tools.box_flow import utc_now, wait_locked, wait_ready
from hil_tools.config import ConfigError, load_config
from hil_tools.person_flow import make_slot_ready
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


@pytest.fixture(scope="session")
def operator(request):
    """the person at the box; instructions and codes go to the terminal, answers come from the keyboard"""
    if request.config.getoption("capture") != "no":
        pytest.fail("the tests with a person at the box need pytest -s", pytrace=False)
    from hil_tools.operator import Operator

    person = Operator.on_terminal()
    yield person
    person.close()


@pytest.fixture
def manual_box(request, operator, online_box, proxy, api, board, hil_config):
    """the online box with the door closed and the key inside, before and after a test with a person"""
    operator.title(f"test: {request.node.name}")
    make_slot_ready(operator, api, board, online_box["id"], hil_config.slot)
    yield online_box
    #a failed test may have left the link cut or the door open
    proxy.restore()
    wait_ready(api, online_box["id"], READY_TIMEOUT_S)
    make_slot_ready(operator, api, board, online_box["id"], hil_config.slot)
    operator.say("test terminat")


@pytest.fixture
def slot_cabin(manual_box, api, hil_config):
    return api.slot(manual_box["id"], hil_config.slot)["cabinId"]


@pytest.fixture
def reservations(slot_cabin, api, operator):
    """creates confirmed test reservations around now; the open ones are cancelled after the test"""
    around = (utc_now() - timedelta(days=2), utc_now() + timedelta(days=2))
    stuck = api.cancel_test_reservations(slot_cabin, *around)
    assert not stuck, ("a test reservation of an earlier run is still checked in; put the key back with its "
                       "departure pin or recreate the test stack (hil-stack.ps1 down, then up)")

    def create():
        #the arrival pin works from check-in, so the stay started an hour ago
        now = utc_now().replace(second=0, microsecond=0)
        return api.create_test_reservation(slot_cabin, now - timedelta(hours=1), now + timedelta(days=1))

    yield create
    stuck = api.cancel_test_reservations(slot_cabin, *around)
    if stuck:
        operator.say("o rezervare de test a ramas CHECKED_IN; check-out-ul se face cand cheia revine in cutie")


@pytest.fixture
def staff_card(slot_cabin, api, hil_config):
    """the staff card of HIL_STAFF_CARD_UID, registered for the cabin of the slot and revoked afterwards"""
    if hil_config.staff_card_uid is None:
        pytest.skip("HIL_STAFF_CARD_UID is not set, the card tests need the uid of a real staff card")
    api.revoke_test_cards()
    card = api.register_test_card(hil_config.staff_card_uid, [slot_cabin])
    yield card
    api.revoke_test_cards()
