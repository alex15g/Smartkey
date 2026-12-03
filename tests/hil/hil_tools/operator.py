"""the person at the box: instructions on the terminal and answers read with a time limit

everything is written to the terminal device (CONOUT$ on windows, /dev/tty elsewhere) and not to stdout,
so a code shown to the person cannot end up in a redirected output, a log file or a report
"""

import queue
import sys
import threading
import time

from .waiting import Deadline, HilTimeout

YES = ("d", "da", "y", "yes")
NO = ("n", "nu", "no")
#time a person gets for one physical action or one answer
PERSON_S = 120


class OperatorError(AssertionError):
    """the tests cannot talk to the person"""


def parse_yes_no(text):
    """True for yes, False for no, None for anything else"""
    answer = text.strip().lower()
    if answer in YES:
        return True
    if answer in NO:
        return False
    return None


def open_terminal():
    path = "CONOUT$" if sys.platform == "win32" else "/dev/tty"
    try:
        return open(path, "w", encoding="utf-8")
    except OSError as err:
        raise OperatorError(f"no terminal to talk to the person ({path}): {err.strerror}") from None


def _read_lines(stream, answers):
    for line in stream:
        answers.put(line)
    #end of input, the next question fails at once instead of waiting
    answers.put(None)


class Operator:
    def __init__(self, out, answers, clock=time.monotonic):
        self._out = out
        self._answers = answers
        self._clock = clock

    @classmethod
    def on_terminal(cls, stdin=None):
        """instructions on the terminal device, answers from the standard input of pytest -s"""
        answers = queue.Queue()
        reader = threading.Thread(target=_read_lines, args=(stdin or sys.stdin, answers), name="operator-input",
                                  daemon=True)
        reader.start()
        return cls(open_terminal(), answers)

    def close(self):
        try:
            self._out.close()
        except OSError:
            pass

    def _write(self, text):
        self._out.write(text + "\n")
        self._out.flush()

    def title(self, text):
        self._write("")
        self._write("=" * 72)
        self._write(f"[hil] {text}")

    def say(self, text):
        self._write(f"[hil] {text}")

    def steps(self, lines):
        for number, line in enumerate(lines, start=1):
            self._write(f"[hil]   {number}. {line}")

    def show_code(self, label, secret):
        """the only place where a code reaches the person: the terminal, nowhere else"""
        self._write(f"[hil] {label}: {secret.reveal()}")

    def _drop_old_answers(self):
        #an enter pressed too early must not answer the next question
        while True:
            try:
                if self._answers.get_nowait() is None:
                    self._answers.put(None)
                    return
            except queue.Empty:
                return

    def _next_line(self, deadline, what):
        try:
            line = self._answers.get(timeout=max(deadline.remaining(), 0.01))
        except queue.Empty:
            raise HilTimeout(f"no answer from the person to {what!r} within {deadline.seconds:g} s") from None
        if line is None:
            self._answers.put(None)
            raise OperatorError("the input of the terminal is closed, run pytest -s from an interactive terminal")
        return line

    def ask_yes_no(self, question, timeout=PERSON_S):
        self._drop_old_answers()
        deadline = Deadline(timeout, self._clock)
        self._write(f"[hil] {question} (d/n)")
        while True:
            answer = parse_yes_no(self._next_line(deadline, question))
            if answer is not None:
                return answer
            self._write("[hil] raspunde cu d (da) sau n (nu)")

    def check(self, question, failure, timeout=PERSON_S):
        """a yes/no confirmation of something only a person can see or hear; no fails the test"""
        if not self.ask_yes_no(question, timeout):
            raise AssertionError(f"{failure} (the person answered no to: {question})")

    def wait_enter(self, text, timeout=PERSON_S):
        self._drop_old_answers()
        deadline = Deadline(timeout, self._clock)
        self._write(f"[hil] {text}, apoi apasa Enter")
        self._next_line(deadline, text)
