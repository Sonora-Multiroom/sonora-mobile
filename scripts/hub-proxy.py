#!/usr/bin/env python3
"""A forwarding proxy in front of the hub, to test the app against hubs that cannot be had for real.

Point the app's hub address at this machine and the port. Every request is logged. Commands typed on
stdin:

    pass    forward everything (the start state)
    404     answer the event stream with 404, as a hub without it does
    503     answer the event stream with 503 and Retry-After: 30, as a full hub does
    freeze  send nothing on open connections and leave new requests unanswered, without closing
    drop    close the open event streams once

404 and 503 also close the open streams. It listens on all interfaces and has no authentication,
like the hub: run it only for a test.

Standard library only:  python scripts/hub-proxy.py --hub http://multiroom.lan:8080 --port 8081
"""

import argparse
import http.client
import socket
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlsplit

EVENTS_PATH = "/api/v2/events"
# Headers that describe one hop and are set again for the next.
HOP_HEADERS = {"connection", "keep-alive", "transfer-encoding", "content-length", "host", "server", "date"}


class State:
    def __init__(self):
        self.lock = threading.Lock()
        self.stream_status = None  # None, 404 or 503
        self.thawed = threading.Event()
        self.thawed.set()
        self.streams = set()

    def close_streams(self):
        with self.lock:
            streams = list(self.streams)
        for connection in streams:
            close(connection)
        return len(streams)


def close(connection):
    try:
        connection.shutdown(socket.SHUT_RDWR)
    except OSError:
        pass


def log(text):
    print(time.strftime("%H:%M:%S") + f".{int(time.time() * 1000) % 1000:03d} {text}", flush=True)


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    state = State()
    hub = None  # (host, port)

    def log_message(self, *args):
        pass

    def do_GET(self):
        self.handle_one()

    do_PUT = do_POST = do_DELETE = do_GET

    def handle_one(self):
        state = self.state
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        stream = self.command == "GET" and urlsplit(self.path).path == EVENTS_PATH
        if not state.thawed.is_set():
            log(f"{self.command} {self.path} -> no answer (frozen)")
            state.thawed.wait()
            self.close_connection = True
            return
        if stream and state.stream_status is not None:
            self.refuse(state.stream_status)
            return
        try:
            self.forward(body, stream)
        except (OSError, http.client.HTTPException) as error:
            log(f"{self.command} {self.path} -> broken: {error}")
            self.close_connection = True

    def refuse(self, status):
        self.send_response(status)
        if status == 503:
            self.send_header("Retry-After", "30")
        self.send_header("Content-Length", "0")
        self.end_headers()
        log(f"{self.command} {self.path} -> {status} (proxy)")

    def forward(self, body, stream):
        # A stream has keep-alives every 5 s; everything else must answer within the app's longest wait.
        upstream = http.client.HTTPConnection(*self.hub, timeout=40)
        try:
            headers = {k: v for k, v in self.headers.items() if k.lower() not in HOP_HEADERS}
            if body:
                headers["Content-Length"] = str(len(body))
            upstream.request(self.command, self.path, body or None, headers)
            answer = upstream.getresponse()
            if stream and answer.status == 200:
                self.pass_stream(answer)
                return
            data = answer.read()
            if not self.state.thawed.is_set():
                log(f"{self.command} {self.path} -> {answer.status}, held back (frozen)")
                self.state.thawed.wait()
                self.close_connection = True
                return
            self.send_response(answer.status)
            self.copy_headers(answer)
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)
            log(f"{self.command} {self.path} -> {answer.status}")
        finally:
            upstream.close()

    def copy_headers(self, answer):
        for name, value in answer.getheaders():
            if name.lower() not in HOP_HEADERS:
                self.send_header(name, value)

    def pass_stream(self, answer):
        """Line by line, each sent at once: a buffered stream would look like a silent hub."""
        state = self.state
        self.close_connection = True
        self.send_response(200)
        self.copy_headers(answer)
        self.send_header("Transfer-Encoding", "chunked")
        self.send_header("Connection", "close")
        self.end_headers()
        with state.lock:
            state.streams.add(self.connection)
        log(f"GET {self.path} -> 200, stream open")
        frozen = False
        try:
            while True:
                line = answer.readline()
                if not line:
                    break
                if not state.thawed.is_set():
                    frozen = True
                    continue
                # What was held back is lost, so a stream that was frozen cannot go on.
                if frozen:
                    break
                self.wfile.write(f"{len(line):x}\r\n".encode() + line + b"\r\n")
                self.wfile.flush()
        except (OSError, http.client.HTTPException):
            pass
        finally:
            with state.lock:
                state.streams.discard(self.connection)
            close(self.connection)
            log(f"GET {self.path} stream closed")


def command(state, text):
    if text == "pass":
        state.stream_status = None
        state.thawed.set()
        log("forwarding")
    elif text in ("404", "503"):
        state.stream_status = int(text)
        state.thawed.set()
        log(f"stream answers {text}; closed {state.close_streams()} open")
    elif text == "freeze":
        state.thawed.clear()
        log("frozen")
    elif text == "drop":
        log(f"closed {state.close_streams()} open stream(s)")
    elif text:
        log(f"unknown command: {text} (pass, 404, 503, freeze, drop)")


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--hub", required=True, help="the hub's address, e.g. http://multiroom.lan:8080")
    parser.add_argument("--port", type=int, default=8081)
    args = parser.parse_args()
    hub = urlsplit(args.hub)
    if hub.scheme != "http" or not hub.hostname:
        parser.error("--hub must be an http:// address")
    Handler.hub = (hub.hostname, hub.port or 80)

    server = ThreadingHTTPServer(("", args.port), Handler)
    server.daemon_threads = True
    threading.Thread(target=server.serve_forever, daemon=True).start()
    log(f"listening on port {args.port}, forwarding to {args.hub}")
    try:
        for line in sys.stdin:
            command(Handler.state, line.strip())
        # No commands to come (stdin closed): keep forwarding.
        threading.Event().wait()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
