"""the test relay on local sockets only: it forwards, cuts and comes back"""

import socket
import threading

import pytest

from hil_tools.broker_proxy import BrokerProxy
from hil_tools.waiting import wait_until


class EchoServer:
    def __init__(self):
        self.sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        self.sock.bind(("127.0.0.1", 0))
        self.sock.listen(8)
        self.port = self.sock.getsockname()[1]
        self.connections = 0
        threading.Thread(target=self._serve, daemon=True).start()

    def _serve(self):
        while True:
            try:
                conn, _ = self.sock.accept()
            except OSError:
                return
            self.connections += 1
            threading.Thread(target=self._echo, args=(conn,), daemon=True).start()

    @staticmethod
    def _echo(conn):
        with conn:
            try:
                while data := conn.recv(1024):
                    conn.sendall(data)
            except OSError:
                pass

    def close(self):
        self.sock.close()


@pytest.fixture
def relay():
    server = EchoServer()
    proxy = BrokerProxy("127.0.0.1", 0, "127.0.0.1", server.port, connect_timeout=2).start()
    yield proxy, server
    proxy.stop()
    server.close()


def connect(proxy):
    client = socket.create_connection(("127.0.0.1", proxy.port), timeout=3)
    client.settimeout(3)
    return client


def link_is_closed(client):
    try:
        return client.recv(1) == b""
    except OSError:
        return True


def test_forwards_both_ways(relay):
    proxy, server = relay
    with connect(proxy) as client:
        client.sendall(b"MQTT connect")
        assert client.recv(64) == b"MQTT connect"
    assert server.connections == 1 and proxy.accepted == 1


def test_cut_resets_an_open_link(relay):
    proxy, _ = relay
    client = connect(proxy)
    client.sendall(b"ping")
    assert client.recv(64) == b"ping"
    wait_until(lambda: proxy.active() == 1, 3, "the link counted")
    proxy.cut()
    assert link_is_closed(client)
    assert proxy.active() == 0 and proxy.is_cut
    client.close()


def test_new_links_are_refused_while_cut(relay):
    proxy, server = relay
    proxy.cut()
    client = connect(proxy)
    assert link_is_closed(client)
    client.close()
    wait_until(lambda: proxy.refused >= 1, 3, "the refusal counted")
    assert server.connections == 0


def test_restore_lets_the_box_connect_again(relay):
    proxy, _ = relay
    proxy.cut()
    proxy.restore()
    with connect(proxy) as client:
        client.sendall(b"again")
        assert client.recv(64) == b"again"


def test_a_missing_broker_closes_the_link():
    server = EchoServer()
    port = server.port
    server.close()
    proxy = BrokerProxy("127.0.0.1", 0, "127.0.0.1", port, connect_timeout=1).start()
    try:
        client = connect(proxy)
        assert link_is_closed(client)
        client.close()
        wait_until(lambda: proxy.refused >= 1, 3, "the refusal counted")
    finally:
        proxy.stop()


def test_stop_frees_the_port():
    proxy = BrokerProxy("127.0.0.1", 0, "127.0.0.1", 9).start()
    port = proxy.port
    proxy.stop()
    again = BrokerProxy("127.0.0.1", port, "127.0.0.1", 9)
    wait_until(lambda: _can_start(again), 5, "the port free again")
    again.stop()


def _can_start(proxy):
    try:
        proxy.start()
    except OSError:
        return False
    return True
