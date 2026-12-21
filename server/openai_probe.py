"""Minimal fixed synthetic probe; deploy behind an authenticated HTTPS reverse proxy."""
import hmac
import json
import os
import re
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, HTTPServer

API_URL = "https://api.openai.com/v1/responses"
PROBE = {"probe": "synthetic"}


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def run_probe(key, model):
    body = json.dumps({"model": model, "input": "Reply with the word OK.",
                       "max_output_tokens": 64, "store": False}).encode()
    req = urllib.request.Request(API_URL, data=body, headers={
        "Authorization": "Bearer " + key, "Content-Type": "application/json"}, method="POST")
    try:
        with urllib.request.build_opener(NoRedirect()).open(req, timeout=30) as response:
            raw = response.read(65537)
            if len(raw) > 65536:
                return 502
            data = json.loads(raw)
            # Successful completed text generation, never forward raw model output.
            if data.get("status") != "completed":
                return 502
            if any(isinstance(part.get("text"), str) and part["text"].strip()
                   for item in data.get("output", []) if item.get("type") == "message"
                   for part in item.get("content", []) if part.get("type") == "output_text"):
                return 200
            return 502
    except urllib.error.HTTPError as error:
        return error.code if error.code in (400, 401, 403, 404, 422, 429, 503) else 502
    except (OSError, ValueError, TypeError, AttributeError):
        return 502


class Handler(BaseHTTPRequestHandler):
    def setup(self):
        super().setup()
        self.connection.settimeout(10)

    def log_message(self, *_):
        pass

    def reply(self, code):
        data = b'{"ok":true}' if code == 200 else b'{"ok":false}'
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Connection", "close")
        self.end_headers()
        self.wfile.write(data)
        self.close_connection = True

    def do_POST(self):
        if self.path != "/openai/probe":
            return self.reply(404)
        supplied = self.headers.get("Authorization", "")
        expected = "Bearer " + self.server.probe_token
        if not hmac.compare_digest(supplied.encode(), expected.encode()):
            return self.reply(401)
        try:
            length = int(self.headers.get("Content-Length", "-1"))
            if not 1 <= length <= 64 or self.headers.get("Transfer-Encoding"):
                return self.reply(400)
            if json.loads(self.rfile.read(length)) != PROBE:
                return self.reply(400)
        except (ValueError, OSError):
            return self.reply(400)
        self.reply(run_probe(self.server.openai_key, self.server.openai_model))


def main():
    key = os.environ["OPENAI_API_KEY"]
    model = os.environ["OPENAI_MODEL"]
    token = os.environ["SHD_PROBE_TOKEN"]
    if not key or not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._:/@+-]{0,127}", model):
        raise SystemExit("Invalid server configuration")
    if not re.fullmatch(r"[A-Za-z0-9_-]{32,128}", token) or token.startswith("sk-") or token == key:
        raise SystemExit("Use a separate high-entropy probe token")
    # HTTP is loopback only; external TLS and rate limiting are mandatory.
    with HTTPServer(("127.0.0.1", 8787), Handler) as server:
        server.openai_key = key
        server.openai_model = model
        server.probe_token = token
        server.serve_forever()


if __name__ == "__main__":
    main()
