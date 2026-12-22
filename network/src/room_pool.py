#!/usr/bin/env python3
"""Manage standby and requested Bingo backends on Linux."""

from pathlib import Path as P
import os, signal, subprocess, time, fcntl

NET = P(__file__).resolve().parents[1]
JAVA = (
    P(os.environ["JAVA_HOME"]) / "bin/java" if os.environ.get("JAVA_HOME") else "java"
)
IDLE = 120
ALIVE = NET / "pool.alive"
running = True
children = {}
WARM_FREE = 3650
SHED_FREE = 2450
# Keep a reserve for logins and allow only one background start at a time.
# The larger high watermark prevents a just-retired spare from bouncing.
retry = {}
pause_warm = 0.0


def folder(i):
    return NET / ("fabric" if i == 1 else f"fabric{i}") / "mx-results"


def quiescent(path):
    if not fresh(path / "room.state", 9):
        return False
    row = (path / "room.state").read_text().strip().split("|")
    return (
        len(row) == 9
        and row[0] == "WAITING"
        and row[1] == "0"
        and not any(fresh(x, 25) for x in path.glob("in-*.ticket"))
    )


def spawn(i, now, spare):
    root = folder(i)
    for f in ["busy", "room.state", "stopping"]:
        (root / f).unlink(missing_ok=True)
    (root / "starting").touch()
    if not spare:
        (root / "start").unlink(missing_ok=True)
    retry[i] = now + 240
    print("warm" if spare else "requested", i, flush=True)
    try:
        p = launch(i)
    except Exception:
        (root / "starting").unlink(missing_ok=True)
        (root / "busy").touch()
        raise
    children[i] = dict(p=p, occupied=now, stop=0, ready=False, spare=spare)


def maintain():
    global pause_warm
    now = time.monotonic()
    if not running or now < pause_warm or (NET / "pool.pause").exists():
        return
    # Never race a manual request, a player transfer, or another JVM startup.
    if any((folder(i) / "start").exists() for i in range(2, 5)):
        return
    if any(not c["ready"] or c["stop"] or c.get("guard") for c in children.values()):
        return
    if free_mib() < WARM_FREE or not quiescent(folder(1)):
        return
    if any(not quiescent(folder(i)) for i in children):
        return
    for i in range(2, 5):
        if i in children or now < retry.get(i, 0):
            continue
        root = folder(i)
        if any(
            (root / n).exists() for n in ("start", "starting", "stopping", "backend")
        ):
            continue
        if fresh(root / "busy", 60) or any(
            fresh(f, 25) for f in root.glob("in-*.ticket")
        ):
            continue
        spawn(i, now, True)
        pause_warm = now + 6
        return


def stop(*_):
    global running
    running = False


def free_mib():
    return (
        int(
            next(
                line.split()[1]
                for line in P("/proc/meminfo").read_text().splitlines()
                if line.startswith("MemAvailable:")
            )
        )
        // 1024
    )


def fresh(p, t):
    try:
        return time.time() - p.stat().st_mtime < t
    except FileNotFoundError:
        return False


def budget(available, other):
    # Choose a heap and worker count once per JVM. Never evict an active room.
    if available >= 3200 and other == 0:
        return 2120, 5
    if available >= 2850:
        return 1920, 3
    return 1664, 2


def launch(i):
    active = sum(not quiescent(folder(j)) for j in children)
    heap, workers = budget(free_mib(), active)
    print("room", i, "heap MiB", heap, "active processors", workers, flush=True)
    root = NET / f"fabric{i}"
    props = (root / "server.properties").read_text()
    lines = props.splitlines()
    if (
        "server-ip=127.0.0.1" not in lines
        or f"server-port={int(os.environ.get('MX_PAPER_PORT', '25568')) + i}"
        not in lines
        or "enable-rcon=false" not in lines
    ):
        raise ValueError(f"Unexpected network settings for {root.name}")
    cmd = [
        str(JAVA),
        "-XX:-UseContainerSupport",
        f"-XX:ActiveProcessorCount={workers}",
        "-XX:+UseG1GC",
        "-Xms192m",
        f"-Xmx{heap}m",
        "-XX:MaxGCPauseMillis=150",
        "-XX:G1PeriodicGCInterval=60000",
        "-Dfile.encoding=UTF-8",
        f"-Dmx.room={i}",
        "-jar",
        "fabric-server-launch.jar",
        "nogui",
    ]
    proc = subprocess.Popen(cmd, cwd=root, stdin=subprocess.PIPE)
    print("started", i, "PID", proc.pid, flush=True)
    return proc


def retire(proc):
    try:
        proc.stdin.write(b"stop\n")
        proc.stdin.flush()
    except (OSError, ValueError):
        pass


def step(i):
    global pause_warm
    folder = NET / f"fabric{i}" / "mx-results"
    status = folder / "room.state"
    start = folder / "start"
    busy = folder / "busy"
    boot = folder / "starting"
    end = folder / "stopping"
    now = time.monotonic()
    if i in children:
        (folder / "backend").touch()
        info = children[i]
        p = info["p"]
        if p.poll() is not None:
            print("stopped", i, p.returncode, flush=True)
            if not info["stop"]:
                busy.touch()
                retry[i] = now + 240
            for f in (boot, end, status, folder / "backend"):
                f.unlink(missing_ok=True)
            p.stdin.close()
            del children[i]
            return
        if info["stop"]:
            end.touch()
            if now - info["stop"] > 80:
                p.terminate()
            return
        if start.exists():
            start.unlink(missing_ok=True)
            info["occupied"] = now
        if fresh(status, 12):
            stage, count, *_ = status.read_text().strip().split("|")
            boot.unlink(missing_ok=True)
            info["ready"] = True
            if (
                count != "0"
                or stage != "WAITING"
                or any(fresh(x, 25) for x in folder.glob("in-*.ticket"))
            ):
                info["occupied"] = now
            elif (
                now - info["occupied"] >= 30
                and free_mib() < SHED_FREE
                and not any(c["stop"] for c in children.values())
                and not start.exists()
                and quiescent(folder)
                and not any(c.get("guard") for c in children.values())
            ):
                # Publish stopping before the final safety check.
                end.touch()
                info["guard"] = now
                return
            if info.get("guard"):
                if (
                    count != "0"
                    or stage != "WAITING"
                    or now - info["occupied"] < 30
                    or not quiescent(folder)
                    or free_mib() >= SHED_FREE
                ):
                    end.unlink(missing_ok=True)
                    info.pop("guard", None)
                    return
                if now - info["guard"] < 3:
                    return
                if any(
                    j != i and (c["stop"] or c.get("guard") and j < i)
                    for j, c in children.items()
                ):
                    end.unlink(missing_ok=True)
                    info.pop("guard", None)
                    return
                retry[i] = now + IDLE
                pause_warm = now + IDLE
                print("idle memory relief", i, flush=True)
                info["stop"] = now
                end.touch()
                retire(p)
        elif not info["ready"]:
            boot.touch()
            if now - info["occupied"] > 180:
                print("start timeout", i, flush=True)
                busy.touch()
                info["stop"] = now
                retire(p)
        return
    if not start.exists():
        return
    if not fresh(start, 175):
        start.unlink(missing_ok=True)
        return
    if any(not info["ready"] for info in children.values()):
        return
    if free_mib() < 2250:
        print("waiting for memory", i, free_mib(), flush=True)
        busy.touch()
        start.unlink(missing_ok=True)
        return
    spawn(i, now, False)


if __name__ == "__main__":
    os.umask(0o077)
    lock = (NET / ".pool.lock").open("w")
    fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
    for sig in (signal.SIGINT, signal.SIGTERM):
        signal.signal(sig, stop)
    try:
        for i in range(2, 5):
            directory = NET / f"fabric{i}" / "mx-results"
            if not directory.is_dir():
                raise FileNotFoundError(directory)
            for name in ["room.state", "starting", "stopping", "busy", "backend"]:
                (directory / name).unlink(missing_ok=True)
        while running:
            ALIVE.touch()
            if free_mib() < 2250:
                (NET / "pool.low").touch()
            else:
                (NET / "pool.low").unlink(missing_ok=True)
            for i in range(2, 5):
                try:
                    step(i)
                except (OSError, ValueError) as exc:
                    print("room poll", i, exc, flush=True)
            try:
                maintain()
            except (OSError, ValueError) as exc:
                print("prewarm", exc, flush=True)
            time.sleep(0.5)
    finally:
        ALIVE.unlink(missing_ok=True)
        for info in children.values():
            retire(info["p"])
        deadline = time.monotonic() + 78
        for info in children.values():
            try:
                info["p"].wait(max(1, deadline - time.monotonic()))
            except subprocess.TimeoutExpired:
                info["p"].terminate()
