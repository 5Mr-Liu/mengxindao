#!/usr/bin/env python3
"""Start the private backends first and only expose a ready lobby."""

import fcntl
import json
import os
from pathlib import Path
import signal
import socket
import subprocess
import sys
import time

ROOT = Path(__file__).resolve().parent
NET = ROOT / "network"
PID = NET / ".controller"
JAVA = ROOT / "java/bin/java"
procs = []


def log(name):
    return ROOT / "console" / (name + ".log")


def launch(name, directory, command):
    print("Starting", name, flush=True)
    with log(name).open("wb") as output:
        proc = subprocess.Popen(
            command,
            cwd=directory,
            stdin=subprocess.PIPE,
            stdout=output,
            stderr=subprocess.STDOUT,
            start_new_session=True,
        )
    procs.append((name, proc))
    return proc


def check():
    for name, p in procs:
        if p.poll() is not None:
            raise RuntimeError(
                f"{name} exited with status {p.returncode}. See {log(name)}"
            )


def wait_for(name, text, timeout=480):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        check()
        if text in log(name).read_text(errors="replace"):
            return
        time.sleep(1)
    raise RuntimeError(f"Timeout starting {name}. See {log(name)}")


def shutdown():
    # The room pool handles its own children. Give each server time to save.
    for name, p in reversed(procs):
        if p.poll() is not None:
            continue
        try:
            if name == "pool":
                p.terminate()
            else:
                p.stdin.write(b"shutdown\n" if name == "velocity" else b"stop\n")
                p.stdin.flush()
        except (OSError, ValueError):
            pass
    for name, p in reversed(procs):
        try:
            p.wait(timeout=95)
        except subprocess.TimeoutExpired:
            p.terminate()
            p.wait(timeout=40)
    print("Services stopped", flush=True)


def java(jar, heap, cpus):
    return [
        JAVA,
        "-Dfile.encoding=UTF-8",
        f"-XX:ActiveProcessorCount={cpus}",
        "-Xms128m",
        f"-Xmx{heap}m",
        "-XX:+UseG1GC",
        "-jar",
        jar,
    ]


def stop(*_):
    raise SystemExit(0)


def serve():
    os.umask(0o077)
    config = json.loads((NET / "ports.json").read_text())
    port = config["port"]
    os.environ.update(JAVA_HOME=str(ROOT / "java"), MX_PAPER_PORT=str(port + 3))
    (ROOT / "console").mkdir(exist_ok=True)
    lock = (NET / ".controller.lock").open("w")
    fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
    for key in [0, 3, 4, 5, 6, 7]:
        with socket.socket() as s:
            s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            s.bind((config["host"] if key == 0 else "127.0.0.1", port + key))
    PID.write_text(str(os.getpid()))
    for sig in (signal.SIGINT, signal.SIGTERM):
        signal.signal(sig, stop)
    try:
        launch("paper", ROOT, java("paper.jar", 1800, 3) + ["nogui"])
        launch(
            "bingo",
            NET / "fabric",
            java("fabric-server-launch.jar", 1550, 3) + ["nogui"],
        )
        wait_for("bingo", "Done (")
        wait_for("paper", "Done (", 720)
        output = log("paper").read_text(errors="replace")
        for name in [
            "MengXinLobby",
            "MengXinBeds",
            "MengXinSkyWars",
            "MengXinBingo",
            "MengXinTntRun",
            "MengXinPvP",
            "AuthMe",
            "BedWars1058",
            "HungerGames",
            "IridiumSkyblock",
            "DeluxeMenus",
        ]:
            if f"Enabling {name} " not in output or f"Disabling {name} " in output:
                raise RuntimeError(f"{name} failed. See {log('paper')}")
        # Initial BedWars arena imports can finish several seconds after Paper reports ready.
        expected = {p.stem for p in (ROOT / "plugins/BedWars1058/Arenas").glob("*.yml")}
        for _ in range(150):
            check()
            output = log("paper").read_text(errors="replace")
            if all("Load done: " + arena in output for arena in expected):
                break
            time.sleep(1)
        else:
            raise RuntimeError(
                "Some BedWars arenas failed to load. See console/paper.log"
            )
        state = NET / "fabric/mx-results/room.state"
        for _ in range(90):
            check()
            if state.is_file() and time.time() - state.stat().st_mtime < 7:
                break
            time.sleep(1)
        else:
            raise RuntimeError("Bingo heartbeat missing")
        if not (NET / "fabric2").is_dir():
            # Only clone a stopped room. The installer normally does this separately.
            raise RuntimeError("Room folders are missing")
        launch("pool", NET, [sys.executable, "src/room_pool.py"])
        launch("velocity", NET / "gate", java("velocity.jar", 320, 2))
        wait_for("velocity", "Listening on", 100)
        print(
            f"Mengxindao ready on {config['host']}:{port}. Press Ctrl+C to stop.",
            flush=True,
        )
        while True:
            check()
            time.sleep(2)
    finally:
        for sig in (signal.SIGINT, signal.SIGTERM):
            signal.signal(sig, signal.SIG_IGN)
        shutdown()
        PID.unlink(missing_ok=True)


def stop_controller():
    pid = int(PID.read_text())
    proc = Path("/proc") / str(pid)
    if (proc / "cwd").resolve() != ROOT or b"run.py" not in (
        proc / "cmdline"
    ).read_bytes().split(b"\0"):
        raise RuntimeError("Controller PID does not belong to this installation")
    os.kill(pid, signal.SIGTERM)


if __name__ == "__main__":
    if sys.argv[1:] == ["--stop"]:
        stop_controller()
    else:
        serve()
