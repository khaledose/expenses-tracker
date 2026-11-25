#!/usr/bin/env python3
"""Tiny local sync API for manual emulator testing.

Usage:
    python tools/mock_sync_server.py --port 8080 --token dev-token

Android emulator:
    adb reverse tcp:8080 tcp:8080
    set sync base URL to http://127.0.0.1:8080 in a debug build

This server deliberately stores nothing. It only validates the batch shape and
returns per-item accepted/rejected results so the outbox can be exercised.
"""

import argparse
import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


class Handler(BaseHTTPRequestHandler):
    token = "dev-token"
    last_batch = []
    last_accepted = []
    last_rejected = []

    def log_message(self, fmt, *args):
        # Keep console output small; do not print transaction bodies.
        print("[mock-sync]", fmt % args)

    def _json(self, status, payload):
        body = json.dumps(payload).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        if self.path == "/health":
            self._json(200, {"ok": True})
        elif self.path == "/state":
            self._json(
                200,
                {
                    "accepted": Handler.last_accepted,
                    "rejected": Handler.last_rejected,
                    "transactions": Handler.last_batch,
                },
            )
        else:
            self._json(404, {"error": "not found"})

    def do_POST(self):
        if self.path not in ("/v1/transactions:batch", "/v1/transactions/batch"):
            self._json(404, {"error": "not found"})
            return

        auth = self.headers.get("Authorization", "")
        if auth != f"Bearer {Handler.token}":
            self._json(401, {"error": "unauthorized"})
            return

        try:
            length = int(self.headers.get("Content-Length", "0"))
            payload = json.loads(self.rfile.read(length) or b"{}")
        except (ValueError, json.JSONDecodeError):
            self._json(400, {"error": "invalid json"})
            return

        accepted = []
        rejected = []
        Handler.last_batch = payload.get("transactions", [])
        for item in payload.get("transactions", []):
            client_id = item.get("clientId")
            if not client_id:
                continue
            if item.get("amountMinor", 0) <= 0:
                rejected.append(
                    {"clientId": client_id, "code": "INVALID_AMOUNT", "retryable": False}
                )
            else:
                accepted.append({"clientId": client_id, "serverId": f"srv-{client_id[:8]}"})

        Handler.last_accepted = accepted
        Handler.last_rejected = rejected
        self._json(200, {"accepted": accepted, "rejected": rejected})


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=8080)
    parser.add_argument("--token", default="dev-token")
    args = parser.parse_args()
    Handler.token = args.token
    server = ThreadingHTTPServer(("127.0.0.1", args.port), Handler)
    print(f"mock sync API on http://127.0.0.1:{args.port} (token {args.token})")
    server.serve_forever()


if __name__ == "__main__":
    main()
