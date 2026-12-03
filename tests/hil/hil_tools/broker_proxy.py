"""a tcp relay between the box and the test broker, so a test can cut the link of the box alone

the board is configured with the address of this relay; the broker, the backend and the development
containers are never touched. while cut, open connections are reset and new ones are closed at once
"""

import socket
import struct
import threading

BUFFER = 4096


def _reset(sock):
    #linger 0 sends a reset, like a link that died, so the broker publishes the last will
    try:
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_LINGER, struct.pack("ii", 1, 0))
    except OSError:
        pass
    try:
        sock.close()
    except OSError:
        pass


class _Pair:
    def __init__(self, client, upstream):
        self.client = client
        self.upstream = upstream
        self._closed = False
        self._lock = threading.Lock()

    def close(self):
        with self._lock:
            if self._closed:
                return False
            self._closed = True
        _reset(self.client)
        _reset(self.upstream)
        return True


class BrokerProxy:
    def __init__(self, listen_host, listen_port, target_host, target_port, connect_timeout=5.0):
        self.listen_host = listen_host
        self.listen_port = listen_port
        self.target_host = target_host
        self.target_port = target_port
        self.connect_timeout = connect_timeout
        self._listener = None
        self._pairs = set()
        self._lock = threading.Lock()
        self._cut = threading.Event()
        self._stopped = threading.Event()
        self.accepted = 0
        self.refused = 0

    @property
    def port(self):
        """the real listening port, useful when it was started on port 0"""
        return self._listener.getsockname()[1] if self._listener else self.listen_port

    @property
    def is_cut(self):
        return self._cut.is_set()

    def active(self):
        with self._lock:
            return len(self._pairs)

    def start(self):
        listener = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        if hasattr(socket, "SO_EXCLUSIVEADDRUSE"):
            #windows: no other program may share the port
            listener.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
        else:
            listener.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        listener.bind((self.listen_host, self.listen_port))
        listener.listen(8)
        listener.settimeout(0.5)
        self._listener = listener
        threading.Thread(target=self._accept_loop, name="broker-proxy", daemon=True).start()
        return self

    def cut(self):
        """resets every open link and refuses new ones until restore"""
        self._cut.set()
        with self._lock:
            pairs = list(self._pairs)
            self._pairs.clear()
        for pair in pairs:
            pair.close()

    def restore(self):
        self._cut.clear()

    def stop(self):
        self._stopped.set()
        self.cut()
        if self._listener is not None:
            try:
                self._listener.close()
            except OSError:
                pass

    def _accept_loop(self):
        while not self._stopped.is_set():
            try:
                client, _ = self._listener.accept()
            except socket.timeout:
                continue
            except OSError:
                return
            if self._cut.is_set():
                self.refused += 1
                _reset(client)
                continue
            self._open(client)

    def _open(self, client):
        try:
            upstream = socket.create_connection((self.target_host, self.target_port), timeout=self.connect_timeout)
        except OSError:
            self.refused += 1
            _reset(client)
            return
        client.settimeout(None)
        upstream.settimeout(None)
        pair = _Pair(client, upstream)
        with self._lock:
            self._pairs.add(pair)
            self.accepted += 1
        threading.Thread(target=self._pump, args=(pair, client, upstream), daemon=True).start()
        threading.Thread(target=self._pump, args=(pair, upstream, client), daemon=True).start()

    def _pump(self, pair, source, target):
        try:
            while True:
                data = source.recv(BUFFER)
                if not data:
                    break
                target.sendall(data)
        except OSError:
            pass
        with self._lock:
            self._pairs.discard(pair)
        pair.close()
