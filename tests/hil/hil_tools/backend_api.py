"""the few calls of the owner api that the hardware tests need

the token and the password stay in memory; a backup code pin is dropped from the answer before it is returned
"""

TEST_LABEL = "hil-auto"


class ApiError(AssertionError):
    def __init__(self, status, method, path, detail):
        self.status = status
        super().__init__(f"{method} {path} answered {status}: {detail}")


class BackendApi:
    def __init__(self, base_url, email, password, timeout=10, session=None):
        if session is None:
            #imported here, so the tool tests run without the hardware packages
            import requests
            session = requests.Session()
        self._session = session
        self._base = base_url.rstrip("/")
        self._email = email
        self._password = password
        self._token = None
        self._timeout = timeout

    def __repr__(self):
        return f"BackendApi({self._base!r})"

    def login(self):
        body = {"email": self._email, "password": self._password}
        answer = self._send("POST", "/api/auth/login", body, authorized=False)
        token = answer.get("accessToken") if isinstance(answer, dict) else None
        if not token:
            raise ApiError(200, "POST", "/api/auth/login", "no access token in the answer")
        self._token = token
        return self

    def _send(self, method, path, body=None, authorized=True, expected=(200, 201, 202, 204)):
        headers = {"Accept": "application/json"}
        if authorized:
            headers["Authorization"] = f"Bearer {self._token}"
        response = self._session.request(method, self._base + path, json=body, headers=headers,
                                         timeout=self._timeout)
        if response.status_code not in expected:
            raise ApiError(response.status_code, method, path, _problem(response))
        if response.status_code == 204 or not response.content:
            return None
        return response.json()

    def request(self, method, path, body=None, expected=(200, 201, 202, 204)):
        """an owner call; an expired access token is renewed once"""
        try:
            return self._send(method, path, body, expected=expected)
        except ApiError as err:
            if err.status != 401:
                raise
        self.login()
        return self._send(method, path, body, expected=expected)

    def key_boxes(self):
        return self.request("GET", "/api/key-boxes")

    def find_box(self, device_id):
        return next((box for box in self.key_boxes() if box["deviceId"] == device_id), None)

    def box(self, box_id):
        box = next((item for item in self.key_boxes() if item["id"] == box_id), None)
        if box is None:
            raise ApiError(404, "GET", "/api/key-boxes", "the test box is not listed")
        return box

    def provision_box(self, device_id, slot, name="HIL test box"):
        """the test box with its slot on a cabin of this owner; repeated runs reuse them"""
        box = self.find_box(device_id)
        if box is None:
            created = self.request("POST", "/api/key-boxes", {"deviceId": device_id, "name": name})
            box = self.box(created["id"])
        if not any(item["slotNumber"] == slot for item in box["slots"]):
            used = {item["cabinId"] for other in self.key_boxes() for item in other["slots"]}
            cabin = next((c for c in self.request("GET", "/api/cabins") if c.get("active") and c["id"] not in used),
                         None)
            if cabin is None:
                raise ApiError(409, "GET", "/api/cabins", "no free active cabin for the test slot")
            self.request("POST", f"/api/key-boxes/{box['id']}/slots", {"slotNumber": slot, "cabinId": cabin["id"]})
            box = self.box(box["id"])
        return box

    def remote_unlock(self, box_id, slot, reason, expected=(202,)):
        return self.request("POST", f"/api/key-boxes/{box_id}/slots/{slot}/unlock", {"reason": reason},
                            expected=expected)

    def commands(self, box_id, limit=20):
        return self.request("GET", f"/api/key-boxes/{box_id}/commands?limit={limit}")

    def command(self, box_id, command_id):
        return next((c for c in self.commands(box_id, 50) if c["id"] == command_id), None)

    def events(self, box_id, limit=50):
        return self.request("GET", f"/api/key-boxes/{box_id}/events?limit={limit}")

    def create_backup_code(self, box_id, slot, valid_days=1):
        answer = self.request("POST", f"/api/key-boxes/{box_id}/slots/{slot}/backup-codes",
                              {"label": TEST_LABEL, "validDays": valid_days})
        #the pin is shown once to a person, a test never needs it
        answer.pop("code", None)
        return answer

    def backup_codes(self, box_id):
        return self.request("GET", f"/api/key-boxes/{box_id}/backup-codes")

    def revoke_backup_code(self, box_id, code_id):
        self.request("DELETE", f"/api/key-boxes/{box_id}/backup-codes/{code_id}")

    def revoke_test_codes(self, box_id):
        """revokes the live codes a test run created, also the ones of an interrupted run"""
        live = [code for code in self.backup_codes(box_id)
                if code.get("label") == TEST_LABEL and code.get("status") == "ACTIVE"]
        for code in live:
            self.revoke_backup_code(box_id, code["id"])
        return len(live)


def _problem(response):
    """the detail of a problem answer; any other body is not echoed"""
    try:
        data = response.json()
    except ValueError:
        return "no json body"
    if isinstance(data, dict):
        return str(data.get("detail") or data.get("title") or "no detail")
    return "no detail"
