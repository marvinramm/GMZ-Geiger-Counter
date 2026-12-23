#!/usr/bin/env python3
# SPDX-License-Identifier: CC-BY-NC-SA-4.0
# Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
"""Behaves like a GMZ-06 in the Wi-Fi network, to test the web interface without a device.

    python mock_server.py                       http://localhost:8080, the PIN appears here in the console
    python mock_server.py --built               serves the page as it is stored in the firmware
    python mock_server.py --rate 45             45 uSv/h, more than the alarm limit
    python mock_server.py --speed 20            timed counts and calibrations run 20 times as fast
    python mock_server.py --rollback            a new firmware "doesn't start", the old version comes back
    python mock_server.py --package test.gmz    only writes a valid firmware package (--hw, --fw) and ends

While it runs, these addresses change the simulated device:

    /mock/rate?v=0.2     dose rate in uSv/h          /mock/drop        closes all connections
    /mock/down?s=10      not reachable for 10 s      /mock/freeze?s=20 connected, but sends nothing
    /mock/card?v=0       SD card: 0 none, 1 ok, 2 error                /mock/battery?v=12

Protocol: docs/PROTOCOL.md. Only needs the Python standard library. Only listens on this computer
unless --host is given.
"""

import argparse
import base64
import hashlib
import json
import math
import random
import secrets
import socket
import struct
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlparse

HERE = Path(__file__).resolve().parent
TUBES = ["SBM-20", "SBM-19 / STS-6", "15 mm (type B)", "Ludlum 44-9", "Custom"]
FACTORS = [0.005732, 0.00177, 0.007746, 0.0004, 0.04]
VOLTS = [400, 400, 450, 450, 450]
INTERNAL = 0.005644
MAX_CLIENTS = 4
LIMITS = {  # key: (type, minimum, maximum)
    "lang": (int, 0, 5), "unit": (int, 0, 1), "time12": (bool, 0, 1), "avg": (int, 0, 3), "input": (int, 0, 1), "tube": (int, 0, 4),
    "cDead": (int, 10, 5000), "cVolts": (int, 250, 450), "cFactor": (float, 0.00005, 0.5), "sound": (bool, 0, 1), "led": (bool, 0, 1),
    "alarmRate": (int, 1, 1000), "alarmDose": (int, 1, 10000), "bright": (int, 5, 100), "timeout": (int, 0, 60), "accent": (int, 0, 7),
    "flip": (bool, 0, 1), "view": (int, 0, 3), "save": (bool, 0, 1), "ble": (bool, 0, 1), "name": (str, 1, 20),
}


class Failed(Exception):
    pass


def poisson(mean):
    if mean > 40:
        return max(0, round(random.gauss(mean, math.sqrt(mean))))
    limit, n, p = math.exp(-mean), 0, random.random()
    while p > limit:
        n += 1
        p *= random.random()
    return n


def package(hw, fw, rev=(0, 255), kind=0, size=300_000):
    image = bytes([0xE9]) + random.Random(1).randbytes(size - 1)
    head = struct.pack("<4sHH16sBBH16sI32s", b"GMZF", 1, 1, hw.encode(), rev[0], rev[1], kind, fw.encode(), len(image), hashlib.sha256(image).digest())
    return head.ljust(128, b"\0") + image


class Device:
    def __init__(self, args):
        self.args = args
        self.lock = threading.RLock()
        self.clients = []
        self.sn, self.fw = "9003776", args.fw
        self.rate, self.card, self.battery = args.rate, 1, args.battery
        self.tokens, self.pin, self.wrong, self.locked = set(), None, 0, 0
        self.down = self.frozen = 0
        self.calibrated = {}
        self.wifi = {"mode": "ap", "ssid": "GMZ-" + self.sn}
        self.defaults()
        self.start()
        self.logs = {"TimingCount000001.txt": self.sample_log("TimingCount000001.txt", 3), "TimingCount000002.txt": self.sample_log("TimingCount000002.txt", 30)}
        for i in range(3, 26):
            self.logs[f"TimingCount{i:06}.txt"] = self.sample_log(f"TimingCount{i:06}.txt", 1)
        threading.Thread(target=self.clock, daemon=True).start()

    def defaults(self):
        self.set = {"name": "GMZ-" + self.sn, "lang": 1, "unit": 0, "time12": False, "avg": 0, "input": 0, "tube": 0, "cDead": 500, "cVolts": 450, "cFactor": 0.04,
                    "sound": True, "led": True, "alarmRate": 30, "alarmDose": 35, "bright": 90, "timeout": 10, "accent": 0, "flip": False, "view": 0, "save": False, "ble": True}

    def start(self):
        """State after switching on."""
        self.boot, self.offset = time.time(), 0
        self.counts, self.dose, self.max, self.alarm = 0, 0.0, 0.0, False
        self.seconds = []
        self.ring, self.minutes = [], [poisson(self.cps() * 60) for _ in range(25)]
        self.count = {"state": "idle", "min": 0, "s": 0, "counts": 0, "cpm": 0, "err": 1, "rate": 0, "file": ""}
        self.cal = {"state": "idle", "why": "", "progress": 0, "left": 0, "int": 0, "ext": 0, "factor": 0, "err": 1}

    # --- Measurement ---------------------------------------------------------

    def factor(self):
        tube = self.set["tube"]
        return self.calibrated.get(tube) or (self.set["cFactor"] if tube == 4 else FACTORS[tube])

    def cps(self):
        return self.rate / (FACTORS[self.set["tube"]] if self.set["input"] else INTERNAL) / 60

    def clock(self):
        due = time.monotonic()
        while True:
            due += 1
            time.sleep(max(0, due - time.monotonic()))
            with self.lock:
                if time.time() < self.down:
                    continue
                live = self.tick()
            if time.time() > self.frozen:
                self.send_all(live)

    def tick(self):
        f, n, speed = self.factor() if self.set["input"] else INTERNAL, poisson(self.cps()), self.args.speed
        self.ring = (self.ring + [n])[-60:]
        self.counts += n
        cpm = sum(self.ring) * 60 / len(self.ring)
        self.seconds = (self.seconds + [round(cpm, 1)])[-120:]
        rate = cpm * f
        self.dose += n * f / 60
        if len(self.ring) > 5:
            self.max = max(self.max, rate)
        c = self.count
        if c["state"] == "running":
            c["s"] += speed
            c["counts"] += n if speed == 1 else poisson(self.cps() * speed)
            c["cpm"] = c["counts"] * 60 / c["s"]
            c["err"] = 1 / math.sqrt(c["counts"]) if c["counts"] else 1
            c["rate"] = c["cpm"] * f
            if c["s"] >= c["min"] * 60:
                self.finish_count()
        self.calibrate(speed)
        alarm = rate >= self.set["alarmRate"] or self.dose >= self.set["alarmDose"]
        if alarm and not self.alarm:
            self.send_all({"ev": "alarm", "rate": rate, "dose": self.dose})
        self.alarm = alarm
        level = 4 if rate >= 100 and rate >= self.set["alarmRate"] else 3 if rate >= self.set["alarmRate"] else 2 if rate >= 3 else 1 if rate >= 0.3 else 0
        flags = self.set["input"] | (self.card == 1) << 2 | alarm << 3 | (c["state"] == "running") << 4 | (self.cal["state"] in ("running", "settling")) << 5 | self.set["sound"] << 6 | 1 << 7
        return {"ev": "live", "flags": flags, "bat": self.battery, "level": level, "cpm": round(cpm), "counts": self.counts, "rate": round(rate, 5), "dose": round(self.dose, 5), "max": round(self.max, 5),
                "volts": VOLTS[self.set["tube"]] if self.set["input"] else 450, "cps": n, "err": round(1 / math.sqrt(sum(self.ring)), 3) if sum(self.ring) else 1}

    def finish_count(self):
        c = self.count
        c["state"], c["s"] = "done", min(c["s"], c["min"] * 60)
        if c["file"]:
            self.logs[c["file"]] = self.sample_log(c["file"], c["min"])
        self.send_all({"ev": "count"})

    def calibrate(self, speed):
        k = self.cal
        if k["state"] not in ("settling", "running"):
            return
        self.cal_s += speed
        total = self.cal_min * 60
        if self.cal_s > 0:
            k["state"] = "running"
            self.cal_n[0] += poisson(self.rate / INTERNAL / 60 * speed)
            self.cal_n[1] += poisson(self.rate / FACTORS[self.set["tube"]] / 60 * 0.95 * speed)
            k["int"], k["ext"] = (x * 60 / self.cal_s for x in self.cal_n)
            k["progress"], k["left"] = min(100, round(self.cal_s / total * 100)), max(0, total - self.cal_s)
        if self.cal_s >= total:
            a, b = self.cal_n
            ok = a >= 400 and b >= 400
            k.update(state="done" if ok else "failed", why="" if ok else "internal" if not a else "external" if not b else "counts", factor=INTERNAL * a / b if b else 0, err=2 * math.sqrt(1 / a + 1 / b) if a and b else 1)
            self.send_all({"ev": "cal"})

    def sample_log(self, name, minutes):
        lines, n = [], 0
        for s in range(1, minutes * 60 + 1):
            n += poisson(self.cps() * (1 + 4 * math.exp(-(((s - minutes * 25) / (minutes * 6)) ** 2))))
            cpm = n * 60 / s
            lines.append(f"{s}\t{round(cpm)}\t{n}\t{cpm * INTERNAL:.3f}".replace(".", ","))
        return ("Allgemeine Daten:\r\nDateiname: /GMZ_Data/TimingCountLogs/" + name + "\r\nStart Datum: 22/12/26 (DD/MM/YY)\r\nStart Zeit: 10/15/00 (HH/MM/SS)\r\nDosis Maßeinheit: uSv/h\r\n"
                "Zählrohr Spannung: 450V\r\nZählrohr Typ: Intern\r\nZählrohr Modell: J305 80 mm\r\nZeit Einheit: s\r\n\r\nZeit\tCPM\tZählungen\tDosis\r\n" + "\r\n".join(lines)
                + f"\r\n\r\nEndzeit: 10/{15 + minutes}/00 (HH/MM/SS)\r\nDurchschnitts CPM: {n / minutes:.2f}\r\nLaufzeit: {minutes},00 min\r\n").encode()

    # --- Connections ---------------------------------------------------------

    def send_all(self, message):
        for c in list(self.clients):
            if c.allowed:
                c.send(message)

    def reboot(self, seconds, delay=0.5):
        def later():
            time.sleep(delay)
            self.down = time.time() + seconds
            self.drop()
            print(f"device is away for {seconds} s" if seconds < 1e6 else "device is switched off")
            with self.lock:
                self.start()
        threading.Thread(target=later, daemon=True).start()

    def drop(self):
        for c in list(self.clients):
            c.close()

    # --- Commands ------------------------------------------------------------

    def identity(self):
        return {"proto": 1, "hw": self.args.hw, "rev": self.args.rev, "fw": self.fw, "sn": self.sn, "name": self.set["name"], "flash": 16}

    def handle(self, client, m):
        answer = {"id": m.get("id"), "ok": True}
        try:
            cmd = m.get("cmd")
            if cmd in ("hello", "auth"):
                answer.update(self.login(client, cmd, m))
            elif not client.allowed:
                raise Failed("auth")
            else:
                method = getattr(self, "do_" + str(cmd).replace(".", "_"), None)
                if not method:
                    raise Failed("unknown")
                if cmd == "wifi.scan":
                    time.sleep(2.5)
                with self.lock:
                    answer.update(method(m) or {})
        except Failed as e:
            answer = {"id": m.get("id"), "ok": False, "err": e.args[0], **(e.args[1] if len(e.args) > 1 else {})}
        client.send(answer)

    def login(self, client, cmd, m):
        rest = math.ceil(self.locked - time.time())
        if rest > 0:
            raise Failed("auth", {"wait": rest})
        if cmd == "hello":
            self.pin = self.args.pin or f"{secrets.randbelow(10 ** 6):06}"
            print(f"\n  +--------------+\n  |  PIN {self.pin}  |\n  +--------------+\n", flush=True)
            return self.identity()
        if m.get("token") in self.tokens:
            client.allowed = True
            return {"token": m["token"], **self.identity()}
        if "pin" in m and self.pin and m["pin"] == self.pin:
            self.wrong, self.pin = 0, None
            token = secrets.token_hex(16)
            self.tokens.add(token)
            client.allowed = True
            return {"token": token, **self.identity()}
        if "pin" in m:
            self.wrong += 1
            if self.wrong >= 5:
                self.wrong, self.pin, self.locked = 0, None, time.time() + self.args.lock
                raise Failed("auth", {"wait": self.args.lock})
        raise Failed("auth")

    def do_info(self, m):
        t = int(time.time() - self.boot)
        return {**self.identity(), "uptime": t, "cycles": 12.4, "heap": random.randint(130000, 150000), "heapMin": 121344, "cpu0": random.randint(18, 40), "cpu1": random.randint(35, 60), "sd": self.card, "sdMB": 30436 if self.card == 1 else 0,
                "sdUsed": 214 if self.card == 1 else 0, "vbat": 3.98, "ip": "192.168.4.1", "rssi": -57 if self.wifi["mode"] == "sta" else 0, "time": int(time.time() + self.offset), "tested": True, "tubes": TUBES}

    def do_get(self, m):
        mode = {"off": 0, "ap": 1, "sta": 2}[self.wifi["mode"]]
        return {"set": {**self.set, "factor": self.factor(), "calibrated": self.set["tube"] in self.calibrated, "wifi": mode, "ssid": self.wifi["ssid"] if mode == 2 else ""}}

    def do_set(self, m):
        key, v = m.get("key"), m.get("value")
        if key == "factor":
            if v is None:
                self.calibrated.pop(self.set["tube"], None)
            elif isinstance(v, (int, float)) and 0.00005 <= v <= 0.5:
                self.calibrated[self.set["tube"]] = v
            else:
                raise Failed("range")
        elif key not in LIMITS:
            raise Failed("key")
        else:
            kind, low, high = LIMITS[key]
            if kind is str:
                if not isinstance(v, str) or not low <= len(v.strip().encode()) <= high or any(ord(c) < 32 or c in '"\\' for c in v):
                    raise Failed("range")
                v = v.strip()
            elif kind is bool:
                if not isinstance(v, bool):
                    raise Failed("range")
            elif isinstance(v, bool) or not isinstance(v, (int, float)) or not low <= v <= high:
                raise Failed("range")
            if key in ("input", "tube") and self.set[key] != v:
                self.ring = []
            self.set[key] = kind(v)
        self.send_all({"ev": "set", "key": key})

    def do_time(self, m):
        t = m.get("t")
        if not isinstance(t, int) or not 1704067200 <= t <= 4070908800:
            raise Failed("range")
        self.offset = t - time.time()
        print("clock set to", time.strftime("%Y-%m-%d %H:%M:%S", time.gmtime(t)))

    def do_reset(self, m):
        what = m.get("what")
        if what not in ("dose", "max", "counts"):
            raise Failed("range")
        setattr(self, what, 0)

    def do_history(self, m):
        return {"sec": self.seconds} if m.get("sec") else {"cpm": self.minutes[-60:]}

    def do_count_start(self, m):
        if not isinstance(m.get("min"), int) or not 1 <= m["min"] <= 995:
            raise Failed("range")
        name = f"TimingCount{len(self.logs) + 1:06}.txt" if m.get("sd") and self.card == 1 else ""
        self.count = {"state": "running", "min": m["min"], "s": 0, "counts": 0, "cpm": 0, "err": 1, "rate": 0, "file": name}

    def do_count_stop(self, m):
        if self.count["state"] == "running":
            self.count["state"] = "done"
        return self.count

    def do_count_get(self, m):
        return self.count

    def do_cal_start(self, m):
        if not isinstance(m.get("min"), int) or not 1 <= m["min"] <= 240:
            raise Failed("range")
        self.cal_min, self.cal_s, self.cal_n = m["min"], -6 * self.args.speed, [0, 0]
        self.cal = {"state": "settling", "why": "", "progress": 0, "left": m["min"] * 60, "int": 0, "ext": 0, "factor": 0, "err": 1}

    def do_cal_get(self, m):
        return self.cal

    def do_cal_stop(self, m):
        self.cal["state"] = "idle"

    def do_cal_apply(self, m):
        if self.cal["state"] != "done":
            raise Failed("state")
        self.calibrated[self.set["tube"]] = self.cal["factor"]
        self.cal["state"] = "idle"

    def need_log(self, m):
        if self.card != 1 or m.get("name") not in self.logs:
            raise Failed("card")
        return self.logs[m["name"]]

    def do_files(self, m):
        if self.card != 1:
            raise Failed("card")
        rest = sorted(self.logs)[m.get("skip", 0):]
        return {"files": [{"name": n, "size": len(self.logs[n])} for n in rest[:20]], "more": len(rest) > 20}

    def do_file(self, m):
        data, pos = self.need_log(m), m.get("pos", 0)
        part = data[pos:pos + 1024].decode(errors="ignore")
        return {"text": part, "next": pos + len(part.encode()), "size": len(data)}

    def do_file_delete(self, m):
        self.need_log(m)
        del self.logs[m["name"]]

    def do_wifi(self, m):
        if m.get("mode") not in ("off", "ap", "sta") or (m["mode"] == "sta" and not m.get("ssid")):
            raise Failed("range")
        self.wifi = {"mode": m["mode"], "ssid": m.get("ssid") or "GMZ-" + self.sn}
        print("wifi", m["mode"], self.wifi["ssid"])
        self.reboot(6)

    def do_wifi_get(self, m):
        return {**self.wifi, "ip": "192.168.4.1", "connected": True}

    def do_wifi_scan(self, m):
        return {"nets": [{"ssid": "Laboratory", "rssi": -51, "open": False}, {"ssid": "<img src=x onerror=alert(1)>", "rssi": -60, "open": True}, {"ssid": "Näher & Söhne", "rssi": -74, "open": False}, {"ssid": "Laboratory", "rssi": -80, "open": False}]}

    def do_silence(self, m):
        print("alarm silenced")

    def do_beep(self, m):
        print("beep")

    def do_restart(self, m):
        self.reboot(5)

    def do_off(self, m):
        self.reboot(1e9)

    def do_factory(self, m):
        if m.get("confirm") is not True:
            raise Failed("confirm")
        self.defaults()
        self.calibrated, self.tokens = {}, set()
        self.reboot(5)

    # --- Update --------------------------------------------------------------

    def update(self, stream, length):
        head = stream.read(128)
        if len(head) < 128 or head[:4] != b"GMZF" or struct.unpack_from("<H", head, 4)[0] != 1:
            return "package"
        text = lambda a: head[a:a + 16].split(b"\0")[0].decode("latin-1")
        size = struct.unpack_from("<I", head, 44)[0]
        if text(8) != self.args.hw:
            return "model"
        if self.args.rev and not head[24] <= self.args.rev <= head[25]:
            return "revision"
        if not 65536 <= size <= 0x500000 or size + 128 != length:
            return "size"
        digest, left = hashlib.sha256(), size
        while left:
            block = stream.read(min(16384, left))
            if not block:
                return "interrupted"
            digest.update(block)
            left -= len(block)
            time.sleep(len(block) / 400_000)  # about as slow as the flash of the ESP32
        if digest.digest() != head[48:80]:
            return "checksum"
        if not self.args.rollback:
            self.fw = text(28)
        print("update to", text(28), "- rolled back" if self.args.rollback else "")
        self.reboot(7, 1)
        return ""


class Client:
    def __init__(self, connection):
        self.connection, self.allowed, self.lock = connection, False, threading.Lock()

    def frame(self, code, data):
        n = len(data)
        head = bytes([0x80 | code]) + (bytes([n]) if n < 126 else b"\x7e" + struct.pack(">H", n))
        try:
            with self.lock:
                self.connection.sendall(head + data)
        except OSError:
            self.close()

    def send(self, message):
        self.frame(1, json.dumps(message, ensure_ascii=False).encode())

    def close(self):
        try:
            self.connection.shutdown(socket.SHUT_RDWR)
        except OSError:
            pass


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    device = None

    def log_message(self, text, *args):
        print(self.command, urlparse(self.path).path, args[1] if len(args) > 1 else "")

    def reply(self, status, data=b"", kind="application/json", **headers):
        self.send_response(status)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Connection", "close")
        for k, v in headers.items():
            self.send_header(k.replace("_", "-"), v)
        self.end_headers()
        self.wfile.write(data)
        self.close_connection = True

    def away(self):
        if time.time() < self.device.down:
            self.close_connection = True
            self.connection.close()
            return True

    def do_GET(self):
        url, d = urlparse(self.path), self.device
        q = {k: v[0] for k, v in parse_qs(url.query).items()}
        if url.path.startswith("/mock/"):
            return self.control(url.path[6:], q)
        if self.away():
            return
        if url.path == "/ws":
            return self.websocket()
        if url.path == "/":
            return self.page()
        if url.path == "/log":
            if self.headers.get("X-Token") not in d.tokens:
                return self.reply(401, b'{"ok":false,"err":"auth"}')
            if d.card != 1 or q.get("name") not in d.logs:
                return self.reply(404, b'{"ok":false,"err":"card"}')
            return self.reply(200, d.logs[q["name"]], "text/plain; charset=utf-8", Content_Disposition=f'attachment; filename="{q["name"]}"')
        self.reply(404)

    def page(self):
        if not d_args(self).built:
            return self.reply(200, (HERE / "index.html").read_bytes(), "text/html; charset=utf-8", Cache_Control="no-store")
        sys.path.insert(0, str(HERE.parent / "tools"))
        sys.dont_write_bytecode = True
        import make_web
        data, etag, _ = make_web.build()
        tag = f'"{etag}"'
        if self.headers.get("If-None-Match") == tag:
            return self.reply(304, ETag=tag)
        self.reply(200, data, "text/html; charset=utf-8", Content_Encoding="gzip", Cache_Control="no-cache", ETag=tag)

    def do_POST(self):
        d = self.device
        if self.away():
            return
        if self.path != "/update":
            return self.reply(404)
        if self.headers.get("X-Token") not in d.tokens:
            return self.reply(401, b'{"ok":false,"err":"auth"}')
        error = d.update(self.rfile, int(self.headers.get("Content-Length", 0)))
        self.reply(200, json.dumps({"ok": False, "err": error} if error else {"ok": True}).encode())

    def control(self, what, q):
        d, v = self.device, float(q.get("v", q.get("s", 0)))
        if what == "rate":
            d.rate, d.ring = v, []
        elif what == "battery":
            d.battery = int(v)
        elif what == "card":
            d.card = int(v)
        elif what == "drop":
            d.drop()
        elif what == "down":
            d.down = time.time() + v
            d.drop()
        elif what == "freeze":
            d.frozen = time.time() + v
        else:
            return self.reply(404)
        self.reply(200, b"ok\n", "text/plain")

    def websocket(self):
        d, key = self.device, self.headers.get("Sec-WebSocket-Key", "")
        if len(d.clients) >= MAX_CLIENTS:
            return self.reply(503)
        accept = base64.b64encode(hashlib.sha1((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").encode()).digest()).decode()
        self.send_response(101)
        for k, v in (("Upgrade", "websocket"), ("Connection", "Upgrade"), ("Sec-WebSocket-Accept", accept)):
            self.send_header(k, v)
        self.end_headers()
        self.close_connection = True
        client = Client(self.connection)
        d.clients.append(client)
        print("browser connected,", len(d.clients), "in total")
        busy = 0
        try:
            while True:
                a, b = self.exact(2)
                size, code = b & 127, a & 15
                if size == 126:
                    size = struct.unpack(">H", self.exact(2))[0]
                elif size == 127:
                    break
                mask, data = self.exact(4), self.exact(size)
                data = bytes(x ^ mask[i % 4] for i, x in enumerate(data))
                if code == 8:
                    client.frame(8, data[:2])
                    break
                if code == 9:
                    client.frame(10, data)
                if code == 1 and time.time() > d.frozen:
                    try:
                        m = json.loads(data)
                        assert isinstance(m, dict)
                    except (ValueError, AssertionError):
                        client.send({"ok": False, "err": "json"})
                        continue
                    shown = {k: "***" if k in ("pin", "pass", "token") else v for k, v in m.items()}
                    print("<", json.dumps(shown, ensure_ascii=False))
                    d.handle(client, m)
        except (OSError, EOFError):
            pass
        d.clients.remove(client)
        client.close()
        print("browser disconnected")

    def exact(self, n):
        data = self.rfile.read(n)
        if len(data) < n:
            raise EOFError
        return data


def d_args(handler):
    return handler.device.args


class Server(ThreadingHTTPServer):
    daemon_threads = True

    def handle_error(self, request, address):
        if not isinstance(sys.exc_info()[1], OSError):
            super().handle_error(request, address)


def main():
    p = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    p.add_argument("--host", default="127.0.0.1")
    p.add_argument("--port", type=int, default=8080)
    p.add_argument("--built", action="store_true", help="serve the compressed page of make_web.py")
    p.add_argument("--rate", type=float, default=0.13, help="dose rate in uSv/h")
    p.add_argument("--speed", type=int, default=1)
    p.add_argument("--battery", type=int, default=84)
    p.add_argument("--pin", help="always the same PIN")
    p.add_argument("--lock", type=int, default=60, help="seconds without login after 5 wrong PINs")
    p.add_argument("--hw", default="GMZ-06")
    p.add_argument("--rev", type=int, default=2)
    p.add_argument("--fw", default="2.0.0")
    p.add_argument("--rollback", action="store_true")
    p.add_argument("--package", metavar="FILE", help="write a firmware package for --hw and --fw")
    args = p.parse_args()
    if args.package:
        Path(args.package).write_bytes(package(args.hw, args.fw))
        return
    Handler.device = Device(args)
    print(f"http://{args.host if args.host != '127.0.0.1' else 'localhost'}:{args.port}", flush=True)
    try:
        Server((args.host, args.port), Handler).serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
