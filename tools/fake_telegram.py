"""Stands in for Telegram in the tests: `/bot…/method` for the server, `/say` and `/heard` for the test."""
import json
from http.server import BaseHTTPRequestHandler, HTTPServer

updates, heard = [], []


class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        body = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))) or "{}")
        method = self.path.rsplit("/", 1)[-1]
        if self.path == "/say":
            updates.append({"update_id": 1000 + len(updates), "message": body})
            result = True
        elif self.path == "/heard":
            result = list(heard)
        elif not self.path.startswith("/bot123:TEST/"):
            return self.answer(401, {"ok": False})
        elif method == "getMe":
            result = {"id": 1, "username": "mizan_test_bot"}
        elif method == "getUpdates":
            result = [u for u in updates if u["update_id"] >= body.get("offset", 0)][: body.get("limit", 100)]
        elif method == "sendMessage":
            heard.append(body)
            result = {"message_id": len(heard)}
        else:
            result = True
        self.answer(200, {"ok": True, "result": result})

    def answer(self, code, value):
        data = json.dumps(value).encode()
        self.send_response(code)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


HTTPServer(("", 8099), Handler).serve_forever()
