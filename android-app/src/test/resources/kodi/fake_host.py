"""Stands in for KodiPluginService and the app around _cosmi_sandbox.py, for KodiSandboxTest.

usage: fake_host.py <sandbox.py> <bundle.zip> <out dir>
"""
import _socket
import json
import os
import struct
import sys
import threading

script, bundle, out = sys.argv[1:4]

# One CA, named only in os.environ: OpenSSL can't see the variable, as in an Android app process.
CA = """-----BEGIN CERTIFICATE-----
MIIBTTCB9KADAgECAhQbwmxxsMNwtD/oA7Xke1sHi4z6rzAKBggqhkjOPQQDAjAM
MQowCAYDVQQDDAF0MCAXDTI2MTIzMDE4NDU1NFoYDzIxMjYxMjA2MTg0NTU0WjAM
MQowCAYDVQQDDAF0MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEeEf3zbQQyJ/A
VzxLcfGpCblAXAq2p0gXYdSdxrOfLQ6XyJXe2cm7KoH5ijG1SntovpTe5Tk4Yd3N
bVmT74avoaMyMDAwHQYDVR0OBBYEFJ2f6LE2X4H49j+JJBw0GLK++3PnMA8GA1Ud
EwEB/wQFMAMBAf8wCgYIKoZIzj0EAwIDSAAwRQIgSg84CEl2od7GQzaCS3p5qY05
jZKDp5AgIDAyfEDOe5MCIQCVZVrxnkbbPnYnx1dewIuyKXdDxBS0+UsQ7MVSCkb4
fw==
-----END CERTIFICATE-----
"""
os.environ["SSL_CERT_FILE"] = os.path.join(out, "ca.pem")
with open(os.environ["SSL_CERT_FILE"], "w") as f:
    f.write(CA)
os.unsetenv("SSL_CERT_FILE")


def pair():
    a, b = _socket.socketpair() if hasattr(_socket, "socketpair") else (None, None)
    return a, b


def read_exact(fd, n):
    data = b""
    while len(data) < n:
        chunk = os.read(fd, n - len(data))
        if not chunk:
            raise EOFError
        data += chunk
    return data


def read_until(fd, marker):
    data = b""
    while marker not in data:
        chunk = os.read(fd, 4096)
        if not chunk:
            break
        data += chunk
    return data


control_host, control_python = pair()
control = control_host.detach()
connects, frames, served, unlistened = [], [], [], []


def reply(message):
    head = json.dumps(message).encode()
    os.write(control, struct.pack(">II", len(head), 0) + head)


def answer_http(fd):
    """The public web, as far as the add-on can tell."""
    request = read_until(fd, b"\r\n\r\n")
    body = b"hello from " + request.split(b" ")[1]
    os.write(fd, b"HTTP/1.1 200 OK\r\nContent-Length: %d\r\nConnection: close\r\n\r\n" % len(body) + body)
    os.close(fd)


def play(listener):
    """The player opening the add-on's local stream."""
    app, addon = pair()
    fd = app.detach()
    os.write(listener, struct.pack(">I", addon.detach()))
    os.write(fd, b"GET /stream HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n")
    data = b""
    while True:
        chunk = os.read(fd, 4096)
        if not chunk:
            break
        data += chunk
    served.append(data.decode())


def serve():
    players = []
    try:
        while True:
            head_len, size = struct.unpack(">II", read_exact(control, 8))
            head = json.loads(read_exact(control, head_len))
            payload = read_exact(control, size)
            op = head["op"]
            if op == "connect":
                connects.append("%s:%d" % (head["host"], head["port"]))
                if head["host"] == "public.example":
                    ours, theirs = pair()
                    threading.Thread(target=answer_http, args=(ours.detach(),), daemon=True).start()
                    reply({"id": head["id"], "fd": theirs.detach()})
                else:
                    reply({"id": head["id"], "error": "blocked"})
            elif op == "listen":
                ours, theirs = pair()
                listener = ours.detach()
                reply({"id": head["id"], "port": head["port"] or 40123, "fd": theirs.detach()})
                if head["port"]:
                    continue
                player = threading.Thread(target=play, args=(listener,), daemon=True)
                players.append(player)
                player.start()
            elif op == "unlisten":
                unlistened.append(head["port"])
            elif op == "changes":
                frames.append((head, payload))
            elif op == "results":
                with open(os.path.join(out, "results.json"), "wb") as f:
                    f.write(payload)
            elif op == "done":
                with open(os.path.join(out, "log.txt"), "wb") as f:
                    f.write(payload)
                return
    finally:
        for p in players:
            p.join(5)


host = threading.Thread(target=serve)
host.start()

with open(bundle, "rb") as f:
    bundle_bytes = f.read()
bundle_read, bundle_write = os.pipe()


def feed():
    with os.fdopen(bundle_write, "wb") as w:
        w.write(bundle_bytes)


threading.Thread(target=feed, daemon=True).start()
os.environ["KPY_CTL_FD"] = str(control_python.detach())
os.environ["KPY_BUNDLE_FD"] = str(bundle_read)
real_open = open
with real_open(script, "rb") as f:
    code = compile(f.read(), script, "exec")
exec(code, {"__name__": "__main__"})
host.join(20)

# The sandbox patched the file functions of this interpreter, for /kodi only: real paths still work.
for i, (head, payload) in enumerate(frames):
    with real_open(os.path.join(out, "change%d.json" % i), "w") as f:
        json.dump(head, f)
    with real_open(os.path.join(out, "change%d.bin" % i), "wb") as f:
        f.write(payload)
with real_open(os.path.join(out, "host.json"), "w") as f:
    json.dump({"connects": connects, "served": served, "unlistened": unlistened}, f)
