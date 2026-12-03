"""the owner api client against a fake http session, no backend needed"""

import json
from datetime import datetime, timezone

import pytest

from hil_tools.backend_api import CARD_LABEL, TEST_GUEST_EMAIL, TEST_LABEL, ApiError, BackendApi
from hil_tools.secret import Secret

PASSWORD = "not-a-real-password-2"


class FakeResponse:
    def __init__(self, status, body=None):
        self.status_code = status
        self.content = b"" if body is None else json.dumps(body).encode("utf-8")
        self._body = body

    def json(self):
        if self._body is None:
            raise ValueError("no body")
        return self._body


class FakeSession:
    """answers from a list of (method, path suffix, status, body), records every call"""

    def __init__(self, answers):
        self.answers = list(answers)
        self.calls = []

    def request(self, method, url, json=None, headers=None, timeout=None):
        self.calls.append((method, url, json, headers))
        expected_method, suffix, status, body = self.answers.pop(0)
        assert method == expected_method and url.endswith(suffix), f"unexpected call {method} {url}"
        return FakeResponse(status, body)


def make(answers):
    session = FakeSession([("POST", "/api/auth/login", 200, {"accessToken": "token-1"})] + answers)
    return BackendApi("http://127.0.0.1:8090/", "demo@smartkey.local", PASSWORD, session=session).login(), session


def test_login_sends_the_token_afterwards():
    api, session = make([("GET", "/api/key-boxes", 200, [])])
    assert api.key_boxes() == []
    assert session.calls[1][3]["Authorization"] == "Bearer token-1"
    assert PASSWORD not in repr(api)


def test_an_expired_token_is_renewed_once():
    api, session = make([
        ("GET", "/api/key-boxes", 401, {"title": "Unauthorized"}),
        ("POST", "/api/auth/login", 200, {"accessToken": "token-2"}),
        ("GET", "/api/key-boxes", 200, []),
    ])
    assert api.key_boxes() == []
    assert session.calls[-1][3]["Authorization"] == "Bearer token-2"


def test_errors_show_the_problem_detail_and_never_other_bodies():
    api, _ = make([("POST", "/unlock", 409, {"detail": "the key box is offline"})])
    with pytest.raises(ApiError) as failure:
        api.remote_unlock("box-1", 1, "a reason")
    assert failure.value.status == 409 and "the key box is offline" in str(failure.value)

    api, _ = make([("GET", "/api/key-boxes", 500, ["internal", "stack"])])
    with pytest.raises(ApiError) as failure:
        api.key_boxes()
    assert "stack" not in str(failure.value)


def test_the_pin_of_a_new_backup_code_is_dropped():
    created = {"id": "code-1", "slotNumber": 1, "label": TEST_LABEL, "code": "12345678",
               "validFrom": "2026-12-03T10:00:00Z", "validUntil": "2026-12-04T10:00:00Z"}
    api, session = make([("POST", "/slots/1/backup-codes", 201, created)])
    answer = api.create_backup_code("box-1", 1)
    assert "code" not in answer and "12345678" not in repr(answer)
    assert session.calls[1][2] == {"label": TEST_LABEL, "validDays": 1}


def test_only_live_test_codes_are_revoked():
    codes = [
        {"id": "a", "label": TEST_LABEL, "status": "ACTIVE"},
        {"id": "b", "label": TEST_LABEL, "status": "USED"},
        {"id": "c", "label": "owner code", "status": "ACTIVE"},
    ]
    api, session = make([
        ("GET", "/backup-codes", 200, codes),
        ("DELETE", "/backup-codes/a", 204, None),
    ])
    assert api.revoke_test_codes("box-1") == 1
    assert session.answers == []


def test_provision_reuses_a_box_with_its_slot():
    box = {"id": "box-1", "deviceId": "hil-box-01", "slots": [{"slotNumber": 1, "cabinId": "cabin-1"}]}
    api, session = make([("GET", "/api/key-boxes", 200, [box])])
    assert api.provision_box("hil-box-01", 1) == box
    assert session.answers == []


def test_provision_registers_the_box_and_takes_a_free_cabin():
    other = {"id": "box-0", "deviceId": "other", "slots": [{"slotNumber": 1, "cabinId": "cabin-used"}]}
    new_box = {"id": "box-1", "deviceId": "hil-box-01", "slots": []}
    with_slot = dict(new_box, slots=[{"slotNumber": 1, "cabinId": "cabin-free"}])
    api, session = make([
        ("GET", "/api/key-boxes", 200, [other]),
        ("POST", "/api/key-boxes", 201, dict(new_box, mqttCredentials=None)),
        ("GET", "/api/key-boxes", 200, [other, new_box]),
        ("GET", "/api/key-boxes", 200, [other, new_box]),
        ("GET", "/api/cabins", 200, [{"id": "cabin-used", "active": True}, {"id": "cabin-off", "active": False},
                                     {"id": "cabin-free", "active": True}]),
        ("POST", "/api/key-boxes/box-1/slots", 201, with_slot),
        ("GET", "/api/key-boxes", 200, [other, with_slot]),
    ])
    assert api.provision_box("hil-box-01", 1) == with_slot
    assert session.calls[2][2] == {"deviceId": "hil-box-01", "name": "HIL test box"}
    assert session.calls[6][2] == {"slotNumber": 1, "cabinId": "cabin-free"}


def test_provision_fails_clearly_without_a_free_cabin():
    box = {"id": "box-1", "deviceId": "hil-box-01", "slots": []}
    api, _ = make([
        ("GET", "/api/key-boxes", 200, [box]),
        ("GET", "/api/key-boxes", 200, [box]),
        ("GET", "/api/cabins", 200, []),
    ])
    with pytest.raises(ApiError, match="no free active cabin"):
        api.provision_box("hil-box-01", 1)


def test_reservation_pins_come_back_only_as_secrets():
    issued = {"reservationId": "r-1", "arrivalCode": "111222", "departureCode": "333444",
              "arrivalFrom": "2026-12-03T09:00:00Z", "arrivalUntil": "2026-12-04T08:00:00Z"}
    api, _ = make([("POST", "/api/reservations/r-1/access-code", 201, issued)])
    codes = api.issue_access_codes("r-1")
    assert (codes.arrival.reveal(), codes.departure.reveal()) == ("111222", "333444")
    assert "111222" not in repr(codes) and "333444" not in repr(codes)
    assert "arrivalCode" not in codes.windows and codes.windows["arrivalFrom"] == "2026-12-03T09:00:00Z"


def test_a_backup_code_for_a_person_is_a_secret():
    created = {"id": "code-1", "label": TEST_LABEL, "code": "12345678"}
    api, _ = make([("POST", "/slots/1/backup-codes", 201, created)])
    answer, pin = api.create_backup_code_for_person("box-1", 1)
    assert pin.reveal() == "12345678" and "code" not in answer


def test_only_open_test_reservations_are_cancelled():
    listed = [
        {"id": "a", "guestEmail": TEST_GUEST_EMAIL, "status": "CONFIRMED"},
        {"id": "b", "guestEmail": TEST_GUEST_EMAIL, "status": "CHECKED_IN"},
        {"id": "c", "guestEmail": TEST_GUEST_EMAIL, "status": "CHECKED_OUT"},
        {"id": "d", "guestEmail": "guest@example.test", "status": "CONFIRMED"},
    ]
    api, session = make([
        ("GET", "&to=2026-12-05T00:00:00Z", 200, listed),
        ("POST", "/api/reservations/a/cancel", 200, {"id": "a", "status": "CANCELLED"}),
    ])
    start = datetime(2026, 12, 1, tzinfo=timezone.utc)
    stuck = api.cancel_test_reservations("cabin-1", start, datetime(2026, 12, 5, tzinfo=timezone.utc))
    assert [item["id"] for item in stuck] == ["b"]
    assert "from=2026-12-01T00:00:00Z" in session.calls[1][1] and session.answers == []


def test_a_test_reservation_is_one_guest_on_a_reserved_domain():
    api, session = make([("POST", "/api/reservations/manual", 201, {"id": "r-1", "status": "CONFIRMED"})])
    api.create_test_reservation("cabin-1", datetime(2026, 12, 3, 9, tzinfo=timezone.utc),
                                datetime(2026, 12, 4, 9, tzinfo=timezone.utc))
    assert session.calls[1][2] == {"cabinId": "cabin-1", "guestName": "HIL Test Guest", "guestEmail": TEST_GUEST_EMAIL,
                                   "guestCount": 1, "checkIn": "2026-12-03T09:00:00Z",
                                   "checkOut": "2026-12-04T09:00:00Z"}


def test_test_cards_are_registered_and_only_they_are_revoked():
    cards = [{"id": "a", "label": CARD_LABEL, "status": "ACTIVE"}, {"id": "b", "label": CARD_LABEL, "status": "REVOKED"},
             {"id": "c", "label": "cleaning team", "status": "ACTIVE"}]
    api, session = make([
        ("POST", "/api/staff-cards", 201, {"id": "a", "label": CARD_LABEL, "status": "ACTIVE"}),
        ("GET", "/api/staff-cards", 200, cards),
        ("DELETE", "/api/staff-cards/a", 204, None),
    ])
    card = api.register_test_card(Secret("DEADBEEF"), ["cabin-1"])
    assert session.calls[1][2] == {"label": CARD_LABEL, "uid": "DEADBEEF", "cabinIds": ["cabin-1"]}
    assert "DEADBEEF" not in repr(card)
    assert api.revoke_test_cards() == 1 and session.answers == []
