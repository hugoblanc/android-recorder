#!/usr/bin/python3
"""Receives the phone's transcripts and files them where meet-transcriber's MCP server reads them.

Installed by scripts/pair-mac.sh. Its folder holds the certificate and the token shared with the phone.
"""
import hmac
import json
import os
import re
import ssl
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

HOME = Path(__file__).resolve().parent
TRANSCRIPTS = Path.home() / ".meet-transcriber" / "transcripts"
PORT = int(os.environ["RECORDER_PORT"])
MAX_BYTES = 20 * 1024 * 1024
TOKEN = (HOME / "token").read_text().strip()


class Handler(BaseHTTPRequestHandler):
    timeout = 30

    def do_POST(self):
        given = self.headers.get("Authorization", "")
        if not hmac.compare_digest(given.encode(), f"Bearer {TOKEN}".encode()):
            return self.answer(401)
        if self.path != "/transcripts":
            return self.answer(404)
        length = self.headers.get("Content-Length", "")
        if not length.isdigit() or int(length) > MAX_BYTES:
            return self.answer(413)
        try:
            transcript = json.loads(self.rfile.read(int(length)))
            name = transcript["id"]
            # The prefix keeps the phone from overwriting a Google Meet transcript.
            if not re.fullmatch(r"phone-[0-9_-]+", name):
                raise ValueError(name)
        except (ValueError, KeyError, TypeError):
            return self.answer(400)
        TRANSCRIPTS.mkdir(parents=True, exist_ok=True)
        # Written aside then renamed, so that a half-written file is never read.
        partial = TRANSCRIPTS / f"{name}.part"
        partial.write_text(json.dumps(transcript, ensure_ascii=False, indent=2), encoding="utf-8")
        partial.replace(TRANSCRIPTS / f"{name}.json")
        self.answer(204)

    def answer(self, status):
        self.send_response(status)
        self.send_header("Content-Length", "0")
        self.send_header("Connection", "close")
        self.end_headers()


def main():
    os.umask(0o077)
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(HOME / "cert.pem", HOME / "key.pem")
    server = ThreadingHTTPServer(("", PORT), Handler)
    # The handshake waits for the handler's thread: a silent client must not block the others.
    server.socket = context.wrap_socket(server.socket, server_side=True, do_handshake_on_connect=False)
    server.serve_forever()


if __name__ == "__main__":
    main()
