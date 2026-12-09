"""Exercise the launcher and a pinned Linux Mihomo build in disposable network namespaces.

Run with unshare --user --map-root-user --net python3 test_tun_handoff.py LAUNCHER CORE.
This is host evidence. Android VpnService routing and permissions require device tests.
"""

import array
import fcntl
import json
import os
from pathlib import Path
import secrets
import socket
import struct
import subprocess
import sys
import tempfile
import time
from concurrent.futures import ThreadPoolExecutor
from contextlib import ExitStack
from urllib.request import Request, urlopen


MARK = 92
IPV4 = "192.0.2.2"
IPV6 = "2001:db8:1::2"
TUN = "kiyori-proof"


def ip(*args):
    subprocess.run(["ip", *args], check=True)


def stop(process):
    if process.poll() is None:
        process.terminate()
        try:
            process.wait(timeout=3)
        except subprocess.TimeoutExpired:
            process.kill()
            process.wait(timeout=3)


def dns_reply(query):
    end = 12
    labels = []
    while query[end]:
        length = query[end]
        labels.append(query[end + 1 : end + 1 + length])
        end += length + 1
    end += 5
    if labels != [b"transport-proof", b"example"]:
        return query[:2] + b"\x81\x83\x00\x01" + b"\x00" * 6 + query[12:end]
    answer = b"\xc0\x0c\x00\x01\x00\x01\x00\x00\x00\x00\x00\x04"
    return query[:2] + b"\x81\x80\x00\x01\x00\x01" + b"\x00" * 4 + query[12:end] + answer + socket.inet_aton("198.51.100.35")


def peer():
    if not sys.stdin.readline():
        return
    ip("link", "set", "lo", "up")
    ip("addr", "add", IPV4 + "/24", "dev", "peer-proof")
    ip("-6", "addr", "add", IPV6 + "/64", "dev", "peer-proof", "nodad")
    ip("link", "set", "peer-proof", "up")

    def echo_tcp(listener):
        while True:
            conn, _ = listener.accept()
            with conn:
                conn.sendall(conn.recv(1024))

    def answer_udp(listener, transform):
        while True:
            payload, sender = listener.recvfrom(4096)
            listener.sendto(transform(payload), sender)

    def answer_tcp_dns(listener):
        while True:
            conn, _ = listener.accept()
            with conn, conn.makefile("rb") as stream:
                size = struct.unpack("!H", stream.read(2))[0]
                reply = dns_reply(stream.read(size))
                conn.sendall(struct.pack("!H", len(reply)) + reply)

    with ExitStack() as cleanup, ThreadPoolExecutor() as pool:
        for family, address in ((socket.AF_INET, IPV4), (socket.AF_INET6, IPV6)):
            tcp = cleanup.enter_context(socket.socket(family))
            tcp.bind((address, 18080))
            tcp.listen()
            pool.submit(echo_tcp, tcp)
            udp = cleanup.enter_context(socket.socket(family, socket.SOCK_DGRAM))
            udp.bind((address, 18081))
            pool.submit(answer_udp, udp, bytes)
        dns = cleanup.enter_context(socket.socket(socket.AF_INET, socket.SOCK_DGRAM))
        dns.bind((IPV4, 53))
        pool.submit(answer_udp, dns, dns_reply)
        dns_tcp = cleanup.enter_context(socket.socket(socket.AF_INET))
        dns_tcp.bind((IPV4, 53))
        dns_tcp.listen()
        pool.submit(answer_tcp_dns, dns_tcp)
        print("ready", flush=True)


def exchange(family, kind, destination, payload):
    with socket.socket(family, kind) as conn:
        conn.setsockopt(socket.SOL_SOCKET, socket.SO_MARK, MARK)
        conn.settimeout(5)
        conn.connect(destination)
        conn.sendall(payload)
        return conn.recv(4096)


def handoff(launcher, core, fd, args, directory, output=None):
    name = "kiyori-mihomo-" + secrets.token_hex(16)
    with socket.socket(socket.AF_UNIX) as server:
        server.bind("\0" + name)
        server.listen(1)
        server.settimeout(5)
        process = subprocess.Popen(
            [launcher, core, *args],
            cwd=directory,
            env={**os.environ, "KIYORI_MIHOMO_TUN_SOCKET": name},
            stdout=output,
            stderr=subprocess.STDOUT,
        )
        try:
            client, _ = server.accept()
            with client:
                pid, uid, _ = struct.unpack("iii", client.getsockopt(socket.SOL_SOCKET, socket.SO_PEERCRED, 12))
                assert (pid, uid) == (process.pid, os.geteuid())
                assert client.sendmsg([b"K"], [(socket.SOL_SOCKET, socket.SCM_RIGHTS, array.array("i", [fd]))]) == 1
        except BaseException:
            stop(process)
            raise
        return process


def run(launcher, core):
    with ExitStack() as cleanup:
        target = subprocess.Popen(
            ["unshare", "--net", sys.executable, __file__, "--peer"], stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True,
        )
        cleanup.callback(stop, target)
        # The child enters its namespace before reading its stdin.
        own_network = os.readlink("/proc/self/ns/net")
        for _ in range(100):
            if os.readlink(f"/proc/{target.pid}/ns/net") != own_network:
                break
            time.sleep(0.02)
        else:
            raise RuntimeError("peer did not enter its isolated network namespace")
        ip("link", "set", "lo", "up")
        ip("link", "add", "uplink-proof", "type", "veth", "peer", "name", "peer-proof")
        ip("link", "set", "peer-proof", "netns", str(target.pid))
        ip("addr", "add", "192.0.2.1/24", "dev", "uplink-proof")
        ip("-6", "addr", "add", "2001:db8:1::1/64", "dev", "uplink-proof", "nodad")
        ip("link", "set", "uplink-proof", "up")
        target.stdin.write("start\n")
        target.stdin.flush()
        assert target.stdout.readline().strip() == "ready"

        directory = Path(cleanup.enter_context(tempfile.TemporaryDirectory(prefix="kiyori-tun-")))
        with open("/dev/null", "rb") as invalid:
            rejected = handoff(launcher, "/bin/true", invalid.fileno(), [], directory, subprocess.PIPE)
            cleanup.callback(stop, rejected)
            assert rejected.communicate(timeout=5)[0] == b"Mihomo TUN descriptor handoff failed\n"
            assert rejected.returncode == 73
        print("PASS launcher rejects non-TUN file descriptors", flush=True)

        with open("/dev/net/tun", "r+b", buffering=0) as tun:
            fcntl.ioctl(tun.fileno(), 0x400454CA, struct.pack("16sH22x", TUN.encode(), 0x1001))
            ip("addr", "add", "198.18.0.1/30", "dev", TUN)
            ip("-6", "addr", "add", "fdfe:dcba:9876::1/126", "dev", TUN, "nodad")
            ip("link", "set", TUN, "mtu", "1500", "up")
            for family in ("-4", "-6"):
                ip(family, "route", "add", "default", "dev", TUN, "table", "92")
                ip(family, "rule", "add", "fwmark", str(MARK), "lookup", "92")
            config = directory / "config.yaml"
            with socket.socket() as port:
                port.bind(("127.0.0.1", 0))
                controller = port.getsockname()[1]
            secret = secrets.token_hex(32)
            config.write_text(f"""
mode: rule
ipv6: true
log-level: info
external-controller: 127.0.0.1:{controller}
secret: {secret}
tun:
  enable: true
  stack: gvisor
  file-descriptor: 198
  mtu: 1500
  auto-route: false
  auto-detect-interface: false
  inet6-address: [fdfe:dcba:9876::1/126]
  dns-hijack: [any:53, tcp://any:53]
dns:
  enable: true
  enhanced-mode: redir-host
  nameserver: [192.0.2.2]
rules:
  - MATCH,DIRECT
""", encoding="utf-8")
            log_path = directory / "core.log"
            with log_path.open("wb") as log:
                process = handoff(launcher, core, tun.fileno(), ["-d", str(directory), "-f", str(config)], directory, log)
            cleanup.callback(stop, process)
        # The app side released its descriptor. The interface is kept alive by the core alone.
        configs = Request(f"http://127.0.0.1:{controller}/configs", headers={"Authorization": f"Bearer {secret}"})
        for _ in range(150):
            contents = log_path.read_text(encoding="utf-8", errors="replace")
            try:
                with urlopen(configs, timeout=0.2) as result:
                    tun_state = json.load(result)["tun"]
                if tun_state["enable"] and tun_state["file-descriptor"] == 198 and "compatible provider default" in contents:
                    break
            except OSError:
                pass
            if process.poll() is not None:
                raise RuntimeError(contents)
            time.sleep(0.02)
        else:
            raise RuntimeError(contents)
        try:
            for family, address in ((socket.AF_INET, IPV4), (socket.AF_INET6, IPV6)):
                assert "kiyori-proof" in subprocess.check_output(
                    ["ip", "-4" if family == socket.AF_INET else "-6", "route", "get", address, "mark", str(MARK)],
                    text=True,
                )
                for kind, port in ((socket.SOCK_STREAM, 18080), (socket.SOCK_DGRAM, 18081)):
                    payload = secrets.token_bytes(64)
                    assert exchange(family, kind, (address, port), payload) == payload
                print(f"PASS {family.name} TCP and UDP through inherited TUN", flush=True)
            query = b"\x12\x34\x01\x00\x00\x01" + b"\x00" * 6 + b"\x0ftransport-proof\x07example\x00\x00\x01\x00\x01"
            reply = exchange(socket.AF_INET, socket.SOCK_DGRAM, ("198.18.0.2", 53), query)
            assert reply[:2] == query[:2] and reply.endswith(socket.inet_aton("198.51.100.35"))
            payload = struct.pack("!H", len(query)) + query
            reply = exchange(socket.AF_INET, socket.SOCK_STREAM, ("198.18.0.2", 53), payload)
            assert reply[2:4] == query[:2] and reply.endswith(socket.inet_aton("198.51.100.35"))
            print("PASS TCP and UDP DNS hijack with isolated upstream", flush=True)
        except BaseException:
            print(log_path.read_text(encoding="utf-8", errors="replace"), file=sys.stderr)
            raise
        stop(process)
        assert subprocess.run(["ip", "link", "show", TUN], capture_output=True).returncode != 0
        print("PASS transport closed and TUN removed on core exit", flush=True)


if __name__ == "__main__":
    if sys.argv[1:] == ["--peer"]:
        peer()
    elif len(sys.argv) == 3:
        run(*(str(Path(path).resolve()) for path in sys.argv[1:]))
    else:
        raise SystemExit(__doc__)
