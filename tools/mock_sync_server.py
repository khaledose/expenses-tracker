#!/usr/bin/env python3
"""Tiny local sync API for manual emulator testing and integration tests.

Usage:
    python tools/mock_sync_server.py --port 8080 --token dev-token

Android emulator:
    adb reverse tcp:8080 tcp:8080
    set sync base URL to http://127.0.0.1:8080 in a debug build

Endpoints (all authenticated with `Authorization: Bearer <token>`):
    POST /v1/categories:batch    {"categories": [...]}
    POST /v1/profiles:batch      {"profiles": [...]}
    POST /v1/transactions:batch  {"transactions": [...]}
    GET  /state                  last payloads, per-item results, request order
    GET  /health

The server stores nothing on disk and never prints request bodies. It only
validates the batch shape and returns per-item accepted/rejected results so the
outbox, ordering, and tombstones can be exercised. Item payloads deliberately
carry no raw SMS or card suffixes; the server would reject nothing on privacy
grounds because those fields never arrive.
"""

import argparse
import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


ROUTES = {
    "/v1/transactions:batch": ("transactions", "transactions"),
    "/v1/transactions/batch": ("transactions", "transactions"),
    "/v1/profiles:batch": ("profiles", "profiles"),
    "/v1/profiles/batch": ("profiles", "profiles"),
    "/v1/categories:batch": ("categories", "categories"),
    "/v1/categories/batch": ("categories", "categories"),
}


class Handler(BaseHTTPRequestHandler):
    token = "dev-token"
    # HTTP/1.1 + Content-Length keeps the connection alive for OkHttp's pool.
    protocol_version = "HTTP/1.1"
    last_payloads = {}
    accepted = {}
    rejected = {}
    request_order = []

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
                    "order": Handler.request_order,
                    "transactions": Handler.last_payloads.get("transactions", []),
                    "profiles": Handler.last_payloads.get("profiles", []),
                    "categories": Handler.last_payloads.get("categories", []),
                    "accepted": Handler.accepted,
                    "rejected": Handler.rejected,
                },
            )
        else:
            self._json(404, {"error": "not found"})

    def do_POST(self):
        path = self.path.split("?", 1)[0].rstrip("/")
        if path == "/reset":
            Handler.last_payloads = {}
            Handler.accepted = {}
            Handler.rejected = {}
            Handler.request_order = []
            self._json(200, {"ok": True})
            return

        route = ROUTES.get(path)
        if route is None:
            self._json(404, {"error": "not found"})
            return

        auth = self.headers.get("Authorization", "")
        if auth != f"Bearer {Handler.token}":
            self._json(401, {"error": "unauthorized"})
            return

        collection, kind = route
        try:
            length = int(self.headers.get("Content-Length", "0"))
            payload = json.loads(self.rfile.read(length) or b"{}")
        except (ValueError, json.JSONDecodeError):
            self._json(400, {"error": "invalid json"})
            return

        items = payload.get(collection)
        if not isinstance(items, list):
            self._json(422, {"error": f"missing {collection}"})
            return

        accepted = []
        rejected = []
        for item in items:
            client_id = item.get("clientId") if isinstance(item, dict) else None
            if not client_id:
                continue
            if kind == "transactions":
                amount = item.get("amountMinor")
                if not isinstance(amount, int) or amount <= 0:
                    rejected.append(
                        {
                            "clientId": client_id,
                            "code": "INVALID_AMOUNT",
                            "retryable": False,
                        }
                    )
                    continue
                if item.get("profileClientId") is not None and not item.get(
                    "profileClientId"
                ):
                    rejected.append(
                        {
                            "clientId": client_id,
                            "code": "INVALID_PROFILE",
                            "retryable": False,
                        }
                    )
                    continue
            accepted.append(
                {"clientId": client_id, "serverId": f"srv-{kind[:2]}-{client_id[:8]}"}
            )

        Handler.last_payloads[kind] = items
        Handler.accepted[kind] = accepted
        Handler.rejected[kind] = rejected
        Handler.request_order.append(kind)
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
