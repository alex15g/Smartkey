"""the console of the person at the box, with an in-memory terminal and keyboard"""

import io
import queue

import pytest

from hil_tools.operator import Operator, OperatorError, parse_yes_no
from hil_tools.secret import Secret
from hil_tools.waiting import HilTimeout

CODE = "48151623"


class Terminal(io.StringIO):
    """a person who answers only after a question or an enter prompt was shown"""

    def __init__(self, lines, answers):
        super().__init__()
        self._lines = lines
        self._answers = list(answers)

    def write(self, text):
        written = super().write(text)
        if self._answers and ("(d/n)" in text or "raspunde cu" in text or "apasa Enter" in text):
            self._lines.put(self._answers.pop(0))
        return written


def make(*answers):
    lines = queue.Queue()
    terminal = Terminal(lines, answers)
    return Operator(terminal, lines), terminal, lines


def test_yes_and_no_in_romanian_and_english():
    assert [parse_yes_no(text) for text in ("d\n", " DA ", "y", "yes")] == [True] * 4
    assert [parse_yes_no(text) for text in ("n", "Nu\n", "no")] == [False] * 3
    assert parse_yes_no("poate") is None and parse_yes_no("") is None


def test_a_secret_never_shows_its_text():
    secret = Secret(CODE)
    assert CODE not in repr(secret) and CODE not in str(secret) and CODE not in f"{secret}"
    assert secret.reveal() == CODE and len(secret) == 8
    with pytest.raises(ValueError):
        Secret("")


def test_a_code_reaches_only_the_terminal():
    person, terminal, _ = make()
    person.show_code("PIN de sosire", Secret(CODE))
    assert terminal.getvalue() == f"[hil] PIN de sosire: {CODE}\n"


def test_an_unclear_answer_is_asked_again():
    person, terminal, _ = make("poate\n", "d\n")
    assert person.ask_yes_no("vezi ecranul?") is True
    assert "raspunde cu d (da) sau n (nu)" in terminal.getvalue()


def test_no_fails_the_check_with_the_question():
    person, _, _ = make("n\n")
    with pytest.raises(AssertionError, match="the screen is wrong.*vezi ecranul"):
        person.check("vezi ecranul?", "the screen is wrong")


def test_an_answer_given_too_early_is_ignored():
    person, _, lines = make()
    lines.put("d\n")
    with pytest.raises(HilTimeout, match="no answer from the person"):
        person.ask_yes_no("vezi ecranul?", timeout=0.05)
    assert lines.empty()


def test_a_closed_input_fails_at_once_every_time():
    person, _, lines = make()
    lines.put(None)
    for _ in range(2):
        with pytest.raises(OperatorError, match="pytest -s"):
            person.wait_enter("gata", timeout=5)


def test_steps_are_numbered():
    person, terminal, _ = make()
    person.steps(["primul", "al doilea"])
    assert terminal.getvalue().splitlines() == ["[hil]   1. primul", "[hil]   2. al doilea"]
