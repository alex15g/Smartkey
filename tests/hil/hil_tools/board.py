"""the usb serial port of the board: log reader, console and reset"""

import threading
import time

from .serial_log import LogBuffer


class Board:
    def __init__(self, port, baud=115200, log_path=None):
        self.port = port
        self.baud = baud
        self.log = LogBuffer()
        self._log_path = log_path
        self._serial = None
        self._stop = threading.Event()
        self._thread = None
        self._write_lock = threading.Lock()

    def open(self):
        #imported here, so the tool tests run without the hardware packages
        import serial

        port = serial.Serial()
        port.port = self.port
        port.baudrate = self.baud
        port.timeout = 0.2
        #both lines released before opening, otherwise some adapters reset the esp32 at open
        port.dtr = False
        port.rts = False
        port.open()
        self._serial = port
        self._thread = threading.Thread(target=self._read_loop, name="board-serial", daemon=True)
        self._thread.start()
        return self

    def close(self):
        self._stop.set()
        if self._thread is not None:
            self._thread.join(timeout=2)
        if self._serial is not None:
            self._serial.close()

    def _read_loop(self):
        log_file = open(self._log_path, "a", encoding="utf-8") if self._log_path else None
        try:
            while not self._stop.is_set():
                try:
                    raw = self._serial.readline()
                except Exception:
                    #a reset may drop the usb port for a moment
                    time.sleep(0.2)
                    continue
                if not raw:
                    continue
                line = self.log.append(raw)
                if log_file is not None:
                    #the buffer already hid the access details of the console
                    log_file.write(line.text + "\n")
                    log_file.flush()
        finally:
            if log_file is not None:
                log_file.close()

    def reset(self):
        """pulls EN low through rts while dtr keeps IO0 high, the classic esp32 auto reset circuit"""
        mark = self.log.mark()
        self._serial.dtr = False
        self._serial.rts = True
        time.sleep(0.15)
        self._serial.rts = False
        return mark

    def send(self, line):
        """one console line; the console echoes it, so never send a password from a test"""
        with self._write_lock:
            self._serial.write(line.encode("ascii") + b"\n")
            self._serial.flush()

    def reboot(self):
        """software restart through the console command reboot"""
        mark = self.log.mark()
        self.send("reboot")
        return mark
