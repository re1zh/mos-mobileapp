"""Loopback-only replay server. The app talks to it through adb reverse."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from urllib.parse import urlparse, parse_qs
from fixtures import DATA
from threading import Thread, Event
import time

PORT = 18761
recipes = json.loads((DATA/"recipes.json").read_text())["recipes"]
for item in recipes:
    item["image"] = f'http://127.0.0.1:{PORT}/images/{item["id"]}.webp'
images = {urlparse(r["image"]).path: (DATA/"images"/(str(r["id"])+".webp")).read_bytes() for r in recipes}

class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_GET(self):
        path = urlparse(self.path)
        if self.server.offline:
            self.close_connection = True
            return
        if path.path in images:
            content = images[path.path]
            mime = "image/webp"
        elif path.path == "/recipes":
            if not self.server.release_catalog.wait(timeout=6):
                self.server.gate_timeout = True
            params = parse_qs(path.query)
            offset = int(params.get("skip", ["0"])[0])
            limit = int(params.get("limit", ["10"])[0]) or len(recipes)
            content = json.dumps(dict(recipes=recipes[offset:offset+limit], skip=offset,
                                      limit=limit, total=len(recipes))).encode()
            mime = "application/json"
        else:
            self.send_error(404)
            return
        time.sleep(0.03)
        self.send_response(200)
        self.send_header("Content-Type", mime)
        self.send_header("Content-Length", str(len(content)))
        self.end_headers()
        self.wfile.write(content)
        self.server.requests.append([time.time(), self.path, len(content)])

def start():
    server = ThreadingHTTPServer(("127.0.0.1", PORT), Handler)
    server.requests = []
    server.offline = False
    server.release_catalog = Event()
    server.release_catalog.set()
    server.gate_timeout = False
    Thread(target=server.serve_forever, daemon=True).start()
    return server
