"""Exercise room scheduling in a temporary directory without launching Java."""

from pathlib import Path as P
import time, sys, tempfile

sys.path.insert(0, str(P(__file__).resolve().parent / "src"))
import room_pool as m

ready = "WAITING|0|8|game|0||0||0"


class Proc:
    def poll(self):
        return None


class Clock:
    now = 1000

    def monotonic(self):
        return self.now

    def time(self):
        return time.time()


with tempfile.TemporaryDirectory() as d:
    m.NET = P(d)
    m.time = Clock()
    m.launch = lambda i: Proc()
    retired = []
    m.retire = lambda p: retired.append(p)
    m.free_mib = lambda: 6000
    for i in range(1, 5):
        m.folder(i).mkdir(parents=True)
    f = m.folder(1) / "room.state"
    f.write_text(ready)
    m.free_mib = lambda: 2700
    m.maintain()
    assert not m.children
    m.free_mib = lambda: 6000
    for i in (2, 3, 4):
        m.maintain()
        assert i in m.children
        m.time.now += 10
        m.maintain()
        assert len(m.children) == i - 1
        (m.folder(i) / "room.state").write_text(ready)
        m.step(i)
    m.time.now += 188
    for i in m.children:
        m.step(i)
    assert not retired
    m.free_mib = lambda: 2200
    (m.folder(2) / "room.state").write_text("RUNNING|2|8|game|0||2||0")
    (m.folder(3) / "in-test.ticket").touch()
    for i in m.children:
        m.step(i)
    assert m.children[4].get("guard") and not retired
    (m.folder(4) / "start").touch()
    m.time.now += 4
    m.step(4)
    assert not retired and not m.children[4].get("guard")
    m.time.now += 36
    m.step(4)
    m.time.now += 4
    m.step(4)
    assert retired == [m.children[4]["p"]]
    assert m.budget(3000, 1) == (1920, 3) and m.budget(3400, 0) == (2120, 5)
    print("Passed serial warmup, low memory, busy room, tickets, late join, reclaim")
