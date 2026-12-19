"""Run the RedisCollectionSizeIT test against a fresh loopback Redis instance."""

import shutil
import socket
import subprocess
import tempfile
import time
from pathlib import Path

redis = shutil.which("redis-server")
if not redis:
    raise SystemExit("Put redis-server on PATH")
with tempfile.TemporaryDirectory() as tmp:
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = str(sock.getsockname()[1])
    log = Path(tmp) / "redis.log"
    server = subprocess.Popen(
        [
            redis,
            "--bind",
            "127.0.0.1",
            "--port",
            port,
            "--dir",
            tmp,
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
            if server.poll() is not None:
                raise RuntimeError(log.read_text())
            if log.exists() and "Ready to accept connections" in log.read_text():
                break
            time.sleep(0.02)
        else:
            raise RuntimeError("Redis startup timeout")
        subprocess.run(
            [
                "mvn",
                "-B",
                "-ntp",
                "-pl",
                ":a02-spring-boot-starter-redis",
                "-am",
                "-Dtest=RedisCollectionSizeIT",
                "-DforkCount=1",
                "-DreuseForks=false",
                "-Dsurefire.failIfNoSpecifiedTests=false",
                "-Da02.test.redisPort=" + port,
                "test",
            ],
            check=True,
        )
    finally:
        server.terminate()
        server.wait(timeout=10)
