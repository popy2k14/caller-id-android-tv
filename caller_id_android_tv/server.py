"""Caller ID for Android TV: receives reports from the Android app, shows the call on the TV
in the phone's room (app "Notifications for Android TV") and pauses playback."""
import base64
import hashlib
import json
import os
import queue
import threading
import time
import unicodedata
import urllib.request
from email.parser import BytesParser
from email.policy import HTTP
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = 7676
TV_PORT = int(os.environ.get("TV_PORT", 7676))
MAX_BYTES = 5 * 1024 * 1024
HA = os.environ.get("HA_API", "http://supervisor/core/api")
TOKEN = os.environ.get("SUPERVISOR_TOKEN", "")
OFF = {"off", "standby", "unavailable", "unknown", ""}
NO_ROOM = {"unavailable", "unknown", "none", ""}

# Encrypted reports, see SecureBox.java for the format
MAGIC = b"CID1"
SALT = b"caller-id-android-tv"
ROUNDS = 600_000
MAX_AGE = 60  # seconds a report may deviate from our clock

# Icon for contacts without a photo. The TV app always expects an image.
NO_PHOTO = base64.b64decode(
    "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"
)


def log(text):
    print(time.strftime("%H:%M:%S"), text, flush=True)


def ha(path, data=None):
    request = urllib.request.Request(
        f"{HA}/{path}",
        data=None if data is None else json.dumps(data).encode(),
        headers={"Authorization": f"Bearer {TOKEN}", "Content-Type": "application/json"},
    )
    with urllib.request.urlopen(request, timeout=5) as r:
        return json.load(r)


def get_state(entity):
    try:
        return str(ha(f"states/{entity}")["state"])
    except (OSError, ValueError, KeyError) as err:
        log(f"  Cannot read {entity}: {err}")
        return "unavailable"


def parse_form(ctype, body):
    msg = BytesParser(policy=HTTP).parsebytes(
        b"Content-Type: " + ctype.encode("latin-1") + b"\r\n\r\n" + body
    )
    if not msg.is_multipart():
        raise ValueError("not a multipart form")
    return {
        p.get_param("name", header="content-disposition") or "": p.get_payload(decode=True) or b""
        for p in msg.iter_parts()
    }


class Rejected(Exception):
    """A report that is not accepted, with the HTTP status for the phone."""

    def __init__(self, code, reason):
        super().__init__(reason)
        self.code = code


class SecureBox:
    """Opens encrypted reports (AES-256-GCM) and rejects old and repeated ones."""

    def __init__(self, password):
        from cryptography.exceptions import InvalidTag  # only needed with a password
        from cryptography.hazmat.primitives.ciphers.aead import AESGCM
        secret = unicodedata.normalize("NFC", password).encode()
        self.aes = AESGCM(hashlib.pbkdf2_hmac("sha256", secret, SALT, ROUNDS, 32))
        self.invalid = InvalidTag
        self.seen = {}  # nonce -> time after which it can be forgotten
        self.lock = threading.Lock()

    def open(self, data):
        if not data.startswith(MAGIC):
            raise Rejected(401, "not encrypted")
        nonce = data[4:16]
        try:
            plain = self.aes.decrypt(nonce, data[16:], MAGIC)
        except (self.invalid, ValueError):
            raise Rejected(403, "wrong password or damaged") from None
        now = time.time()
        if abs(now - int.from_bytes(plain[:8], "big") / 1000) > MAX_AGE:
            raise Rejected(412, "too old, or the clocks of phone and Home Assistant differ")
        with self.lock:
            self.seen = {n: t for n, t in self.seen.items() if t > now}
            if nonce in self.seen:
                raise Rejected(409, "repeated")
            self.seen[nonce] = now + 2 * MAX_AGE
        end = 10 + int.from_bytes(plain[8:10], "big")
        return plain[10:end].decode("latin-1"), plain[end:]


def show_on_tv(ip, title, text, image, seconds):
    boundary = "call" + os.urandom(12).hex()
    fields = {"type": 0, "title": title, "msg": text, "duration": seconds, "position": 0,
              "app": "Caller ID", "force": "true"}
    body = b"".join(
        f'--{boundary}\r\nContent-Disposition: form-data; name="{k}"\r\n'
        f"Content-Type: text/plain; charset=UTF-8\r\n\r\n{v}\r\n".encode()
        for k, v in fields.items()
    )
    body += (f'--{boundary}\r\nContent-Disposition: form-data; name="filename"; filename="image"\r\n'
             "Content-Type: application/octet-stream\r\n\r\n").encode() + image
    body += f"\r\n--{boundary}--\r\n".encode()
    request = urllib.request.Request(
        f"http://{ip}:{TV_PORT}/", data=body,
        headers={"Content-Type": f"multipart/form-data; boundary={boundary}"},
    )
    with urllib.request.urlopen(request, timeout=5) as r:
        r.read()


class CallManager:
    """Processes the reports one after another and keeps track of active calls."""

    def __init__(self, options):
        self.opt = options
        self.phones = {p["name"].strip().lower(): p for p in options["phones"]}
        self.calls = {}  # phone -> {"tv": TV or None, "paused": bool}
        self.queue = queue.Queue()

    def run(self):
        while True:
            report = self.queue.get()
            try:
                self.handle(*report)
            except Exception as err:  # a single error must not stop the service
                log(f"  Error: {err!r}")

    def find_tv(self, phone):
        room = ""
        for attempt in range(4):  # the room is sometimes unknown for a moment
            room = get_state(phone["room_sensor"])
            if room.strip().lower() not in NO_ROOM:
                break
            sensor, fallback = phone.get("fallback_sensor"), phone.get("fallback_room")
            if sensor and fallback and get_state(sensor) == "on":
                log(f"  Room is unknown, {sensor} is on: using {fallback}")
                room = fallback
                break
            if attempt < 3:
                time.sleep(1)
        for tv in self.opt["tvs"]:
            rooms = {r.strip().lower() for r in tv["rooms"].split(",")}
            if room.strip().lower() in rooms and get_state(tv["player"]) not in OFF:
                log(f"  Room {room}: TV {tv['name']}")
                return tv
        log(f"  Room {room}: no matching TV is on")
        return None

    def press(self, tv, service):
        ha(f"services/media_player/{service}", {"entity_id": tv["player"]})
        log(f"  {tv['name']}: {service}")

    def pause(self, key):
        call = self.calls[key]
        if call["tv"] and not call["paused"]:
            self.press(call["tv"], "media_pause")
            call["paused"] = True

    def handle(self, status, device, name, photo):
        log(f"{device}: {status}, {name}")
        key = device.strip().lower()
        phone = self.phones.get(key)
        if phone is None:
            log(f"  Phone is not configured, known phones: {', '.join(self.phones) or 'none'}")
            return

        if status == "ringing":
            old = self.calls.get(key)
            tv = old["tv"] if old and old["paused"] else self.find_tv(phone)
            self.calls[key] = {"tv": tv, "paused": bool(old and old["paused"])}
            if not tv:
                return
            if self.opt["pause"] == "on_ring":
                try:
                    self.pause(key)
                except (OSError, ValueError) as err:
                    log(f"  Pausing failed: {err}")
            text = self.opt["message"].replace("{phone}", phone["name"])
            show_on_tv(tv["ip"], name, text, photo or NO_PHOTO, self.opt["display_seconds"])
            log(f"  {tv['name']}: call shown")

        elif status == "answered":
            # without ringing first, this is an outgoing call
            if key in self.calls and self.opt["pause"] == "on_answer":
                self.pause(key)

        elif status == "ended":
            call = self.calls.pop(key, None)
            if not call or not call["paused"] or not self.opt["resume"]:
                return
            tv = call["tv"]
            if any(c["paused"] and c["tv"] is tv for c in self.calls.values()):
                log("  Another phone is still in a call, staying paused")
            elif get_state(tv["player"]) in OFF:
                log(f"  {tv['name']} has been turned off")
            else:
                self.press(tv, "media_play")


class Handler(BaseHTTPRequestHandler):
    timeout = 15
    manager = None
    box = None  # set if a password is configured

    def log_message(self, *args):
        pass

    def reply(self, code, text):
        self.send_response(code)
        self.send_header("Content-Type", "text/plain; charset=utf-8")
        self.send_header("Content-Length", str(len(text)))
        self.end_headers()
        self.wfile.write(text)

    def do_GET(self):
        self.reply(200, b"Caller ID for Android TV is running")

    def do_POST(self):
        size = int(self.headers.get("Content-Length") or 0)
        if self.path != "/call" or not 0 < size <= MAX_BYTES:
            self.close_connection = True
            return self.reply(400, b"invalid")
        try:
            ctype, body = self.headers.get("Content-Type", ""), self.rfile.read(size)
            if self.box:
                ctype, body = self.box.open(body)
            elif body.startswith(MAGIC):
                raise Rejected(428, "encrypted, but no password is configured")
            form = parse_form(ctype, body)
            status, device, name = (
                form[k].decode("utf-8", "replace").strip()[:200] for k in ("status", "device", "name"))
        except Rejected as err:
            log(f"Report from {self.client_address[0]} rejected: {err}")
            return self.reply(err.code, str(err).encode())
        except (KeyError, ValueError):
            return self.reply(400, b"invalid")
        self.reply(200, b"OK")
        self.manager.queue.put((status, device, name, form.get("photo")))


def main():
    with open(os.environ.get("OPTIONS_FILE", "/data/options.json"), encoding="utf-8") as f:
        options = json.load(f)
    Handler.manager = CallManager(options)
    password = str(options.get("password") or "").strip()
    if password:
        Handler.box = SecureBox(password)
        if len(password) < 12:
            log("The password is short, 16 or more random characters are recommended")
    for phone in options["phones"]:
        if bool(phone.get("fallback_sensor")) != bool(phone.get("fallback_room")):
            log(f"{phone['name']}: fallback_sensor and fallback_room only work together")
    threading.Thread(target=Handler.manager.run, daemon=True).start()
    log(f"Ready on port {PORT}. Phones: {', '.join(p['name'] for p in options['phones'])}. "
        f"TVs: {', '.join(t['name'] for t in options['tvs'])}. "
        f"Encryption: {'on' if password else 'off'}.")
    ThreadingHTTPServer((os.environ.get("BIND_ADDRESS", ""), PORT), Handler).serve_forever()


if __name__ == "__main__":
    main()
