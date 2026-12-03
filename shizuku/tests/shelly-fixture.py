"""Serve the Android ShellyDeviceTest fixture on the emulator host's loopback interface."""
import argparse
import hashlib
from http.server import BaseHTTPRequestHandler, HTTPServer
import json
import re

DEVICE = "shellyplugsg3-123456789abc"
NONCE = "1730000001"


def digest(value):
    return hashlib.sha256(value.encode()).hexdigest()


class Handler(BaseHTTPRequestHandler):
    def reply(self, code, frame=None):
        self.send_response(code)
        if code == 401:
            self.send_header("WWW-Authenticate", f'Digest realm="{DEVICE}", nonce="{NONCE}", algorithm=SHA-256, qop="auth"')
        self.end_headers()
        if frame:
            self.wfile.write(json.dumps(frame).encode())

    def do_POST(self):
        if self.path != "/rpc":
            return self.reply(404)
        request = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        fields = {key: quoted or raw for key,quoted,raw in re.findall(r'(\w+)=(?:"([^"]*)"|([^, ]+))', self.headers.get("Authorization", ""))}
        expected = digest(":".join([digest(f"admin:{DEVICE}:fixture-pass"), NONCE, "00000001", fields.get("cnonce",""), "auth", digest("POST:/rpc")]))
        if (fields.get("username"), fields.get("uri"), fields.get("response")) != ("admin", "/rpc", expected):
            return self.reply(401)
        server = self.server
        src = DEVICE
        method = request["method"]
        if method == "Shelly.GetDeviceInfo":
            server.reads, server.tag = 0, None
            result = {"id": DEVICE, "ver": "2.0.0"}
        elif request.get("dst") != DEVICE or request["params"].get("id") != 0:
            return self.reply(400)
        elif method == "Switch.Set":
            if request["params"]["on"] is not False or server.reads != 1:
                return self.reply(400)
            server.tag = request["params"]["tag"]
            result = {"was_on": True}
        elif method == "Switch.GetStatus":
            server.reads += 1
            reads = server.reads
            result = {"id":0, "output":reads == 1, "tag":server.tag if reads == 2 else None,
                      "source":"http" if reads < 3 else "button", "apower":4.5, "aenergy":{"total":64.25}}
            if reads == 4:
                src = "shellyplugsg3-ffffffffffff"
        else:
            return self.reply(400)
        self.reply(200, {"id":request["id"], "src":src, "result":result})


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", default=0, type=int)
    args = parser.parse_args()
    with HTTPServer(("127.0.0.1",args.port),Handler) as server:
        print(server.server_port, flush=True)
        server.serve_forever()
