#!/usr/bin/env python3
"""ColoPCRemote PC server.

Creates a virtual mouse + keyboard via /dev/uinput and listens for a phone.

Discovery: phone broadcasts "COLOPC_DISCOVER" over UDP to DISCOVERY_PORT,
           we reply "COLOPC_HERE <tcp_port>" to the sender.
Control:   phone connects over TCP to CONTROL_PORT and sends one command per line:
             M dx dy      move mouse (relative)
             S dy         vertical scroll (positive = up)
             C button     click (left|right|middle)
             D button     button down   (for drag)
             U button     button up
             T text       type text (US layout)
             K name       press a special key (BACKSPACE, ENTER, ESC, TAB, UP, ...)
             P            ping / heartbeat (we answer "P", so the phone can
                          detect a dead connection quickly)
"""

import socket
import threading
import time

from evdev import UInput, ecodes as e

DISCOVERY_PORT = 5051
CONTROL_PORT = 5050
CLIENT_TIMEOUT = 10  # seconds without any message => drop client

BUTTONS = {"left": e.BTN_LEFT, "right": e.BTN_RIGHT, "middle": e.BTN_MIDDLE}

SPECIAL_KEYS = {
    "BACKSPACE": e.KEY_BACKSPACE, "ENTER": e.KEY_ENTER, "ESC": e.KEY_ESC,
    "TAB": e.KEY_TAB, "SPACE": e.KEY_SPACE, "DELETE": e.KEY_DELETE,
    "UP": e.KEY_UP, "DOWN": e.KEY_DOWN, "LEFT": e.KEY_LEFT, "RIGHT": e.KEY_RIGHT,
    "HOME": e.KEY_HOME, "END": e.KEY_END, "PAGEUP": e.KEY_PAGEUP, "PAGEDOWN": e.KEY_PAGEDOWN,
    "F": e.KEY_F, "F11": e.KEY_F11, "F5": e.KEY_F5,
    "VOLUMEUP": e.KEY_VOLUMEUP, "VOLUMEDOWN": e.KEY_VOLUMEDOWN, "MUTE": e.KEY_MUTE,
    "PLAYPAUSE": e.KEY_PLAYPAUSE,
}

# US layout: character -> (keycode, needs_shift)
CHAR_MAP = {}
for c in "abcdefghijklmnopqrstuvwxyz":
    code = getattr(e, "KEY_" + c.upper())
    CHAR_MAP[c] = (code, False)
    CHAR_MAP[c.upper()] = (code, True)
for c, s in zip("1234567890", "!@#$%^&*()"):
    code = getattr(e, "KEY_" + c)
    CHAR_MAP[c] = (code, False)
    CHAR_MAP[s] = (code, True)
for plain, shifted, code in [
    ("-", "_", e.KEY_MINUS), ("=", "+", e.KEY_EQUAL), ("[", "{", e.KEY_LEFTBRACE),
    ("]", "}", e.KEY_RIGHTBRACE), ("\\", "|", e.KEY_BACKSLASH), (";", ":", e.KEY_SEMICOLON),
    ("'", '"', e.KEY_APOSTROPHE), (",", "<", e.KEY_COMMA), (".", ">", e.KEY_DOT),
    ("/", "?", e.KEY_SLASH), ("`", "~", e.KEY_GRAVE),
]:
    CHAR_MAP[plain] = (code, False)
    CHAR_MAP[shifted] = (code, True)
CHAR_MAP[" "] = (e.KEY_SPACE, False)
CHAR_MAP["\n"] = (e.KEY_ENTER, False)
CHAR_MAP["\t"] = (e.KEY_TAB, False)


class VirtualInput:
    def __init__(self):
        keys = set(SPECIAL_KEYS.values()) | {code for code, _ in CHAR_MAP.values()}
        keys |= {e.KEY_LEFTSHIFT} | set(BUTTONS.values())
        caps = {
            e.EV_KEY: sorted(keys),
            e.EV_REL: [e.REL_X, e.REL_Y, e.REL_WHEEL, e.REL_HWHEEL],
        }
        self.dev = UInput(caps, name="ColoPCRemote")
        self.lock = threading.Lock()

    def _key(self, code, value):
        self.dev.write(e.EV_KEY, code, value)
        self.dev.syn()

    def move(self, dx, dy):
        with self.lock:
            self.dev.write(e.EV_REL, e.REL_X, dx)
            self.dev.write(e.EV_REL, e.REL_Y, dy)
            self.dev.syn()

    def scroll(self, dy):
        with self.lock:
            self.dev.write(e.EV_REL, e.REL_WHEEL, dy)
            self.dev.syn()

    def button(self, name, value):
        code = BUTTONS.get(name)
        if code is not None:
            with self.lock:
                self._key(code, value)

    def click(self, name):
        self.button(name, 1)
        self.button(name, 0)

    def press(self, code, shift=False):
        with self.lock:
            if shift:
                self._key(e.KEY_LEFTSHIFT, 1)
            self._key(code, 1)
            self._key(code, 0)
            if shift:
                self._key(e.KEY_LEFTSHIFT, 0)

    def type_text(self, text):
        for ch in text:
            mapped = CHAR_MAP.get(ch)
            if mapped:
                self.press(*mapped)
            else:
                print(f"Cannot type character {ch!r}", flush=True)

    def special(self, name):
        code = SPECIAL_KEYS.get(name.upper())
        if code is not None:
            self.press(code)


def discovery_loop():
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    sock.bind(("", DISCOVERY_PORT))
    print(f"Discovery listening on UDP {DISCOVERY_PORT}", flush=True)
    while True:
        data, addr = sock.recvfrom(1024)
        if data.strip() == b"COLOPC_DISCOVER":
            sock.sendto(f"COLOPC_HERE {CONTROL_PORT}".encode(), addr)


def handle_line(vi, conn, line):
    cmd, _, arg = line.partition(" ")
    if cmd == "M":
        dx, dy = arg.split()
        vi.move(int(dx), int(dy))
    elif cmd == "S":
        vi.scroll(int(arg))
    elif cmd == "C":
        vi.click(arg)
    elif cmd == "D":
        vi.button(arg, 1)
    elif cmd == "U":
        vi.button(arg, 0)
    elif cmd == "T":
        vi.type_text(arg)
    elif cmd == "K":
        vi.special(arg)
    elif cmd == "P":
        conn.sendall(b"P\n")


def handle_client(vi, conn, addr):
    print(f"Client connected: {addr[0]}", flush=True)
    conn.settimeout(CLIENT_TIMEOUT)
    conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
    buf = b""
    try:
        while True:
            chunk = conn.recv(4096)
            if not chunk:
                break
            buf += chunk
            while b"\n" in buf:
                raw, buf = buf.split(b"\n", 1)
                line = raw.decode("utf-8", errors="replace").rstrip("\r")
                if line:
                    try:
                        handle_line(vi, conn, line)
                    except Exception as ex:
                        print(f"Bad command {line!r}: {ex}", flush=True)
    except (socket.timeout, OSError) as ex:
        print(f"Client {addr[0]} dropped: {ex}", flush=True)
    finally:
        # Never leave a button stuck down after a disconnect.
        for name in BUTTONS:
            vi.button(name, 0)
        conn.close()
        print(f"Client disconnected: {addr[0]}", flush=True)


def main():
    vi = VirtualInput()
    threading.Thread(target=discovery_loop, daemon=True).start()

    srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind(("", CONTROL_PORT))
    srv.listen()
    print(f"Control listening on TCP {CONTROL_PORT}", flush=True)
    while True:
        conn, addr = srv.accept()
        threading.Thread(target=handle_client, args=(vi, conn, addr), daemon=True).start()


if __name__ == "__main__":
    main()
