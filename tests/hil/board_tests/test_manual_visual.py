"""what only a person can see and hear: the oled texts, the buzzer and the moving lock

the serial log already proves which screen the firmware chose ("screen OPEN (0/6)"); the person confirms
that the display, the buzzer and the lock really show it
"""

import pytest

from hil_tools.person_flow import (assert_no_click, assert_one_click, owner_unlock, type_code, wait_screen,
                                   wait_state, wrong_code)
from hil_tools.waiting import COMMAND_ACK_S, link_loss_timeout, reconnect_timeout, unlock_cycle_timeout

pytestmark = pytest.mark.hil_manual


def test_idle_screen_shows_locked_and_online(manual_box, operator):
    operator.check("ecranul arata sus ONLINE WIFI+ MQTT+, iar in mijloc SMARTKEY si INTRODU CODUL?",
                   "the idle screen of an online box is wrong")


def test_unlock_shows_open_beeps_once_and_moves_the_lock(manual_box, api, board, operator, hil_config):
    operator.wait_enter("porneste alimentarea de 12 V a incuietorii; urmareste ecranul, buzzer-ul si incuietoarea. "
                        "NU deschide usa")
    mark = owner_unlock(api, board, manual_box["id"], hil_config.slot, "hil test: screen, buzzer and lock")
    assert_one_click(board, mark)
    wait_screen(board, "OPEN", mark, 5)
    operator.check("ecranul arata OK si DESCHIDE USA?", "the unlock screen is wrong")
    operator.check("ai auzit un singur bip scurt?", "the success beep is wrong")
    operator.check("incuietoarea a facut un singur clic si a revenit singura?", "the lock did not move once and return")
    wait_state(board, "WAITING_DOOR_OPEN", "LOCKED", mark, unlock_cycle_timeout())


def test_refused_code_shows_refused_and_a_long_beep(manual_box, board, operator):
    operator.say("urmareste ecranul: mesajul de refuz sta doar 3 s")
    mark = type_code(operator, board, "cod GRESIT", wrong_code())
    board.log.wait_for(r"^DENY command: ok$", COMMAND_ACK_S, since=mark, tag="app", what="the DENY of the wrong code")
    wait_screen(board, "DENIED", mark)
    assert_no_click(board, mark)
    operator.check("ecranul a aratat REFUZAT si COD NEACCEPTAT?", "the refusal screen is wrong")
    operator.check("ai auzit un bip lung, mai lung decat cel de succes?", "the error beep is wrong")
    operator.check("incuietoarea a ramas nemiscata?", "the lock moved on a refused code")


def test_degraded_screen_after_the_link_is_cut(manual_box, proxy, board, operator):
    mark = board.log.mark()
    proxy.cut()
    try:
        board.log.wait_for(r"^mode ONLINE -> DEGRADED$", link_loss_timeout(), since=mark, tag="net",
                           what="mode DEGRADED after the cut")
        operator.check("ecranul arata sus DEGRADED WIFI+ MQTT-, iar in mijloc tot SMARTKEY si INTRODU CODUL?",
                       "the idle screen of a degraded box is wrong")
    finally:
        proxy.restore()
    board.log.wait_for(r"^mode DEGRADED -> ONLINE$", reconnect_timeout(), since=mark, tag="net",
                       what="mode ONLINE after the link came back")
    operator.check("ecranul arata din nou ONLINE WIFI+ MQTT+?", "the screen did not return to ONLINE")
