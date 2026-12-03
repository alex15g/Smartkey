"""a value that a person types or taps, kept out of every repr, assertion message and traceback"""


class Secret:
    __slots__ = ("_value",)

    def __init__(self, value):
        if not isinstance(value, str) or not value:
            raise ValueError("a secret needs a non empty text")
        self._value = value

    def reveal(self):
        """the text itself; only the console of the person and the api body may receive it"""
        return self._value

    def __len__(self):
        return len(self._value)

    def __repr__(self):
        return "Secret(<hidden>)"

    __str__ = __repr__
