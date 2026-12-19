"""Run from the checkout after RedisCollectionSizeIT. Requires Redis 7, JDK 17 and Python 3.10+."""

import os
import re
import shutil
import socket
import socketserver
import subprocess as sp
import tempfile
import threading
import time
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path(__file__).resolve().parent
report = next(
    Path("a02-framework/a02-spring-boot-starter-redis/target/surefire-reports").glob(
        "TEST-*RedisCollectionSizeIT.xml"
    )
)
classpath = ET.parse(report).find('.//property[@name="java.class.path"]').attrib["value"]
redis = shutil.which("redis-server")
if not redis:
    raise SystemExit("Put redis-server on PATH")
print(sp.check_output([redis, "--version"], text=True).strip())
records = {"tx": bytearray(), "rx": bytearray()}


# A throwaway loopback proxy counts bytes BEFORE forwarding them. No INFO,
# MONITOR or other observer commands share the measured Redis connection.
class Wire(socketserver.BaseRequestHandler):
    def handle(self):
        with socket.create_connection(("127.0.0.1", self.server.port)) as server:

            def forward(src, dst, direction):
                try:
                    while block := src.recv(65536):
                        records[direction].extend(block)
                        dst.sendall(block)
                except OSError:
                    pass
                finally:
                    try:
                        dst.shutdown(socket.SHUT_WR)
                    except OSError:
                        pass

            worker = threading.Thread(
                target=forward, args=(self.request, server, "tx"), daemon=True
            )
            worker.start()
            forward(server, self.request, "rx")
            worker.join(timeout=2)


def measure(proxy, size, temp):
    command = [
        "java",
        "-cp",
        temp + os.pathsep + classpath,
        "SizeProbe",
        str(proxy.server_address[1]),
        str(size),
    ]
    with sp.Popen(command, text=True, stdin=sp.PIPE, stdout=sp.PIPE) as child:
        try:
            for line in child.stdout:
                if line.strip() == "READY":
                    break
            else:
                raise RuntimeError("Java probe failed to start")
            for kind in ("list", "set", "map"):
                for method in ("all", "count"):
                    op = kind + "-" + method
                    samples = []
                    for _ in range(5):
                        for b in records.values():
                            b.clear()
                        print(op, file=child.stdin, flush=True)
                        line = child.stdout.readline().strip()
                        assert line == f"RESULT {op} {size}", line
                        request = bytes(records["tx"])
                        cmds = re.findall(rb"\*\d+\r\n\$\d+\r\n([a-zA-Z]+)\r\n", request)
                        assert len(cmds) == 1, (op, cmds)
                        samples.append((cmds[0].decode(), len(request), len(records["rx"])))
                    assert len(set(samples)) == 1, samples
                    print(size, op, *samples[0], sep="\t", flush=True)
            child.stdin.close()
            assert child.wait(timeout=15) == 0
        finally:
            if child.poll() is None:
                child.terminate()


print("N\toperation\tcommand\trequest_bytes\treply_bytes")
with tempfile.TemporaryDirectory() as temp:
    sp.run(
        [
            "javac",
            "-encoding",
            "UTF-8",
            "-proc:none",
            "-cp",
            classpath,
            "-d",
            temp,
            str(root / "SizeProbe.java"),
        ],
        check=True,
    )
    for size in (100, 10000):
        with socket.socket() as s:
            s.bind(("127.0.0.1", 0))
            port = s.getsockname()[1]
        log = Path(temp) / f"{size}.log"
        pr = sp.Popen(
            [
                redis,
                "--bind",
                "127.0.0.1",
                "--port",
                str(port),
                "--dir",
                temp,
                "--save",
                "",
                "--appendonly",
                "no",
                "--logfile",
                str(log),
            ]
        )
        try:
            for _ in range(250):
                if pr.poll() is not None:
                    raise RuntimeError(log.read_text())
                if log.exists() and "Ready to accept connections" in log.read_text():
                    break
                time.sleep(0.02)
            else:
                raise RuntimeError("Redis startup timeout")
            with socketserver.ThreadingTCPServer(("127.0.0.1", 0), Wire) as proxy:
                proxy.port = port
                threading.Thread(target=proxy.serve_forever, daemon=True).start()
                try:
                    measure(proxy, size, temp)
                finally:
                    proxy.shutdown()
        finally:
            pr.terminate()
            pr.wait(timeout=10)
