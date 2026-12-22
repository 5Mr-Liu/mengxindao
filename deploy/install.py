#!/usr/bin/env python3
"""Provision a fresh Mengxindao installation on Linux x86-64."""

import argparse
import platform
import re
import socket
import tempfile
from configure import settings, resources
from setup import APP, BASE, setup_worlds, props, copy
from run import java as java_command
import hashlib, json, os, subprocess, shutil, secrets, sys, time, zipfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path


def digest(p):
    h = hashlib.sha256()
    with p.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def downloads(lock, cache):
    cache.mkdir(parents=True, exist_ok=True)

    def fetch(item):
        name, info = item
        target = cache / info["sha256"]
        if target.is_file() and digest(target) == target.name:
            return
        part = target.with_suffix(".part")
        if part.is_symlink():
            raise RuntimeError(f"Unexpected cache link {part}")
        for url in [info["url"], *info.get("mirrors", [])]:
            result = subprocess.run(
                [
                    "curl",
                    "--proto",
                    "=https",
                    "--proto-redir",
                    "=https",
                    "-fsSL",
                    "-A",
                    "Mengxindao/1.1 (https://github.com/5Mr-Liu/mengxindao)",
                    "--retry",
                    "3",
                    "--retry-all-errors",
                    "--connect-timeout",
                    "25",
                    "--max-time",
                    "3600",
                    "--speed-limit",
                    "8192",
                    "--speed-time",
                    "45",
                    *(["--ipv4"] if "github.com/" in url else []),
                    "-o",
                    str(part),
                    url,
                ]
            )
            if not result.returncode and digest(part) == target.name:
                part.replace(target)
                print("Verified", name, flush=True)
                return
        raise RuntimeError(f"Download or SHA-256 verification failed for {name}")

    with ThreadPoolExecutor(7) as ex:
        list(ex.map(fetch, lock.items()))


sys.path.insert(0, str(APP / "network/src"))
from prepare_rooms import DATABASE, seed_schema


def bootstrap_fabric(root, env):
    backend = root / "network/fabric"
    cmd = java_command("fabric-server-launch.jar", 1350, 3) + ["nogui"]
    cmd[0] = root / "java/bin/java"
    output = root / "fabric-setup.log"
    with output.open("wb") as log:
        proc = subprocess.Popen(
            cmd,
            cwd=backend,
            stdin=subprocess.PIPE,
            stdout=log,
            stderr=subprocess.STDOUT,
            env=env,
        )
        try:
            deadline = time.monotonic() + 480
            state = backend / "mx-results/room.state"
            while not state.is_file():
                if proc.poll() is not None or time.monotonic() > deadline:
                    raise RuntimeError(f"Bingo failed to initialize. See {output}")
                time.sleep(1)
            if not state.read_text().startswith("WAITING|0|"):
                raise RuntimeError("Unexpected Bingo room state")
        finally:
            if proc.poll() is None:
                proc.stdin.write(b"stop\n")
                proc.stdin.flush()
                try:
                    proc.wait(timeout=90)
                except subprocess.TimeoutExpired:
                    proc.terminate()
                    proc.wait(timeout=30)
        if proc.returncode:
            raise RuntimeError(f"Bingo returned {proc.returncode}. See {output}")
    # Only the unexposed staging instance is reinitialized. Never rewrite an installed room.
    db = backend / DATABASE
    fresh = db.with_suffix(".seed")
    seed_schema(db, fresh)
    fresh.replace(db)
    subprocess.run(
        [sys.executable, root / "network/src/prepare_rooms.py"], check=True, env=env
    )


def verify_package():
    lock = json.loads((BASE / "lock.json").read_text())
    archives = json.loads((BASE / "payload.json").read_text())
    if not lock or "deploy/maps.zip" not in archives:
        raise RuntimeError("Incomplete release manifests")
    for name, info in lock.items():
        if not re.fullmatch(r"[a-f0-9]{64}", info["sha256"]) or not all(
            u.startswith("https://") for u in [info["url"], *info.get("mirrors", [])]
        ):
            raise RuntimeError(f"Invalid dependency entry {name}")
    for name, h in archives.items():
        if digest(APP / name) != h:
            raise RuntimeError(f"Invalid release file {name}")
    print(f"Verified {len(archives)} bundled files and checked {len(lock)} dependency entries.")
    return lock, archives


def install(args):
    if args.verify_only:
        verify_package()
        return
    root = args.directory.expanduser().resolve()
    if root.exists() and any(root.iterdir()):
        raise FileExistsError(f"Refusing to overwrite {root}. Use an empty directory.")
    if not args.accept_eula:
        raise SystemExit(
            "Read https://aka.ms/MinecraftEULA and pass --accept-eula only if you agree."
        )
    if (
        platform.system() != "Linux"
        or platform.machine() != "x86_64"
        or sys.version_info < (3, 10)
    ):
        raise SystemExit("Use Linux x86-64 with Python 3.10 or newer.")
    if not shutil.which("curl") or not shutil.which("tar"):
        raise SystemExit("Install curl and tar first.")
    if not 1024 <= args.port <= 65528:
        raise SystemExit("Choose a port between 1024 and 65528.")
    os.umask(0o077)
    root.parent.mkdir(parents=True, exist_ok=True)
    cache = (args.cache or root.parent / ".mengxindao-cache").expanduser().resolve()
    if cache == root or root in cache.parents:
        raise SystemExit("Keep the cache outside the installation.")
    if shutil.disk_usage(root.parent).free < 5 * 1024**3:
        raise SystemExit("Allow at least 5 GiB of free space.")
    for offset in [0, 3, 4, 5, 6, 7]:
        with socket.socket() as s:
            s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            s.bind(
                (
                    "0.0.0.0" if args.public and offset == 0 else "127.0.0.1",
                    args.port + offset,
                )
            )
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as udp:
            host = "0.0.0.0" if args.public and offset == 0 else "127.0.0.1"
            udp.bind((host, args.port + offset))
    lock, archives = verify_package()
    print("Downloading pinned dependencies", flush=True)
    downloads(lock, cache)
    with tempfile.TemporaryDirectory(prefix=".mx-install-", dir=root.parent) as temp:
        stage = Path(temp) / "server"
        stage.mkdir()
        try:
            for name, item in lock.items():
                if name not in ("language.json", "jdk.tar.gz"):
                    copy(cache / item["sha256"], stage / name)
            jdk = stage / "java"
            jdk.mkdir()
            subprocess.run(
                [
                    "tar",
                    "--strip-components=1",
                    "-xzf",
                    cache / lock["jdk.tar.gz"]["sha256"],
                    "-C",
                    jdk,
                ],
                check=True,
            )
            env = dict(os.environ, JAVA_HOME=str(jdk), MX_PAPER_PORT=str(args.port + 3))
            with zipfile.ZipFile(BASE / "maps.zip") as z:
                z.extractall(stage)
            props(stage, args.port + 3)
            print("Preparing Paper, the lobby and arenas", flush=True)
            setup_worlds(stage)
            settings(stage, args.port, not args.test_offline, args.public)
            resources(stage, cache / lock["language.json"]["sha256"])
            print("Initializing four Bingo rooms", flush=True)
            bootstrap_fabric(stage, env)
            for f in ("LICENSE", "README.md", "README.en.md"):
                copy(APP / f, stage / f)
            stage.rename(root)
        except BaseException:
            logs = root.parent / ("install-logs-" + secrets.token_hex(4))
            for f in stage.glob("*.log"):
                copy(f, logs / f.name)
            if logs.exists():
                print("Private diagnostic logs", logs, file=sys.stderr)
            raise
    print("Installed", root, flush=True)
    if not args.install_only:
        os.chdir(root)
        os.execv(sys.executable, [sys.executable, "run.py"])


if __name__ == "__main__":
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument(
        "--directory", "--dir", type=Path, default=Path("mengxindao-server")
    )
    ap.add_argument("--cache", type=Path)
    ap.add_argument("--port", type=int, default=25565)
    ap.add_argument(
        "--accept-eula",
        action="store_true",
        help="Accept the Minecraft EULA for this installation",
    )
    ap.add_argument("--install-only", action="store_true")
    ap.add_argument(
        "--verify-only",
        action="store_true",
        help="Check bundled files and the dependency list without installing a server",
    )
    group = ap.add_mutually_exclusive_group()
    group.add_argument(
        "--public", action="store_true", help="Expose the authenticated Velocity proxy"
    )
    group.add_argument(
        "--test-offline",
        action="store_true",
        help="Use an isolated offline proxy on loopback only",
    )
    install(ap.parse_args())
