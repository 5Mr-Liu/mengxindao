"""Check room initialization with a synthetic database and no Minecraft installation."""

import sqlite3
import tempfile
from contextlib import closing
from pathlib import Path

from src.prepare_rooms import DATABASE, prepare, settings

template = """server-ip=127.0.0.1
server-port=25569
enable-rcon=false
max-players=8
view-distance=5
simulation-distance=4
"""

with tempfile.TemporaryDirectory() as tmp:
    root = Path(tmp).resolve()
    src = root / "network/fabric"
    for name in ("mods", "libraries", "versions", ".fabric", "world"):
        (src / name).mkdir(parents=True)
    for name in ("eula.txt", "fabric-server-launch.jar"):
        (src / name).touch()
    (src / "server.properties").write_text(template)
    (src / DATABASE).parent.mkdir(parents=True)
    (src / DATABASE).with_name("game-options-default.json").write_text("{}")
    with closing(sqlite3.connect(src / DATABASE)) as db:
        db.executescript(
            "PRAGMA user_version=6;"
            "CREATE TABLE GameTeam (id TEXT NOT NULL, game_id TEXT NOT NULL, PRIMARY KEY (id, game_id));"
            "CREATE TABLE GamePlayer (team_id TEXT NOT NULL REFERENCES GameTeam(id) ON DELETE CASCADE,"
            "game_id TEXT NOT NULL, minecraft_id TEXT NOT NULL, PRIMARY KEY (team_id, game_id, minecraft_id));"
            "INSERT INTO GamePlayer VALUES ('t','g','p');"
        )
    prepare(root)
    for room in (2, 3, 4):
        target = root / f"network/fabric{room}"
        assert not (target / "world").exists()
        assert (target / "mx-results").is_dir()
        assert f"server-port={25568+room}" in (target / "server.properties").read_text()
        with closing(sqlite3.connect(target / DATABASE)) as db:
            assert db.execute("SELECT count(*) FROM GamePlayer").fetchone() == (0,)
            assert not db.execute("PRAGMA foreign_key_check").fetchall()
            assert (
                len(db.execute("PRAGMA foreign_key_list(GamePlayer)").fetchall()) == 2
            )
    try:
        prepare(root)
    except FileExistsError:
        pass
    else:
        raise AssertionError("Existing rooms must be preserved")
    try:
        settings(template.replace("enable-rcon=false", "enable-rcon=true"), 2)
    except ValueError:
        pass
    else:
        raise AssertionError("Unexpected template accepted")
    print("Passed room initialization, empty databases and overwrite protection")
