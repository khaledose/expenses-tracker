#!/usr/bin/env python3
"""Tiny OpenAI-compatible parser mock for manual emulator testing.

Usage:
    python tools/mock_openai_server.py --port 11434 --token dev-key

Android emulator:
    adb reverse tcp:11434 tcp:11434
    debug build: base URL http://127.0.0.1:11434/v1
    API key: dev-key
    model: mock-parser

Returns valid extraction JSON. It is a test harness, not a parser.
"""

import argparse
import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


class Handler(BaseHTTPRequestHandler):
    token = "dev-key"

    def log_message(self, fmt, *args):
        print("[mock-openai]", fmt % args)

    def _json(self, status, payload):
        body = json.dumps(payload).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _authorized(self):
        return self.headers.get("Authorization", "") == f"Bearer {Handler.token}"

    def do_GET(self):
        if not self._authorized():
            self._json(401, {"error": {"message": "unauthorized"}})
            return
        if self.path.rstrip("/") in ("/v1/models", "/models"):
            self._json(
                200,
                {
                    "object": "list",
                    "data": [
                        {"id": "mock-parser", "object": "model"},
                        {"id": "mock-parser-2", "object": "model"},
                    ],
                },
            )
        else:
            self._json(404, {"error": {"message": "not found"}})

    def do_POST(self):
        if not self._authorized():
            self._json(401, {"error": {"message": "unauthorized"}})
            return
        if self.path.rstrip("/") not in (
            "/v1/chat/completions",
            "/chat/completions",
        ):
            self._json(404, {"error": {"message": "not found"}})
            return

        try:
            length = int(self.headers.get("Content-Length", "0"))
            request = json.loads(self.rfile.read(length) or b"{}")
        except (ValueError, json.JSONDecodeError):
            self._json(400, {"error": {"message": "bad json"}})
            return

        model = request.get("model", "mock-parser")
        content = {
            "isTransaction": True,
            "merchant": "MOCK MERCHANT",
            "amount": "1.00",
            "currency": "EGP",
            "direction": "DEBIT",
            "category": "SHOPPING",
            "date": "2026-11-21",
            "time": "13:45",
            "instrumentLast4": "4816",
            "reference": None,
        }
        self._json(
            200,
            {
                "id": "chatcmpl-mock",
                "object": "chat.completion",
                "created": 0,
                "model": model,
                "choices": [
                    {
                        "index": 0,
                        "message": {
                            "role": "assistant",
                            "content": json.dumps(content),
                        },
                        "finish_reason": "stop",
                    }
                ],
                "usage": {"prompt_tokens": 1, "completion_tokens": 1, "total_tokens": 2},
            },
        )


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=11434)
    parser.add_argument("--token", default="dev-key")
    args = parser.parse_args()
    Handler.token = args.token
    server = ThreadingHTTPServer(("127.0.0.1", args.port), Handler)
    print(f"mock OpenAI API on http://127.0.0.1:{args.port} (key {args.token})")
    server.serve_forever()


if __name__ == "__main__":
    main()
