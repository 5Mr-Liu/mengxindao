#!/usr/bin/env python3
"""Create empty Bingo rooms from a stopped Fabric template on Linux."""

import os
import re
import shutil
import sqlite3
import tempfile
from contextlib import closing
from pathlib import Path

DATABASE = Path("config/yet-another-minecraft-bingo/bingo.db")


def seed_schema(source, target):
    """Copy the schema expected by YAB 2.9.6 without any player or match rows."""
    with closing(
        sqlite3.connect(source.as_uri() + "?mode=ro", uri=True)
    ) as schema, closing(sqlite3.connect(target)) as empty:
        if schema.execute("PRAGMA user_version").fetchone() != (6,):
            raise ValueError("Expected YAB database schema version 6")
        for (sql,) in schema.execute(
            "SELECT sql FROM sqlite_master WHERE sql IS NOT NULL "
            "AND name NOT LIKE 'sqlite_%' ORDER BY type='table' DESC"
        ):
            # YAB 2.9.6 references a team by id alone, but its key is scoped to a game.
            if sql.startswith("CREATE TABLE GamePlayer ("):
                ref = "team_id TEXT NOT NULL REFERENCES GameTeam(id) ON DELETE CASCADE"
                primary = "PRIMARY KEY (team_id, game_id, minecraft_id)"
                if ref in sql and primary in sql:
                    sql = sql.replace(ref, "team_id TEXT NOT NULL").replace(
                        primary,
                        primary
                        + ", FOREIGN KEY (team_id, game_id) REFERENCES GameTeam(id, game_id) ON DELETE CASCADE",
                    )
            empty.execute(sql)
        empty.execute("PRAGMA user_version=6")
        if (
            empty.execute("PRAGMA integrity_check").fetchone() != ("ok",)
            or empty.execute("PRAGMA foreign_key_check").fetchall()
            or empty.execute("SELECT count(*) FROM GamePlayer").fetchone() != (0,)
        ):
            raise ValueError("Invalid or nonempty room database")
        empty.commit()


def settings(template, room):
    if not {"server-ip=127.0.0.1", "enable-rcon=false"} <= set(template.splitlines()):
        raise ValueError("Bind Fabric to loopback and disable RCON before cloning")
    for key, value in [
        ("server-port", int(os.environ.get("MX_PAPER_PORT", "25568")) + room),
        ("max-players", 8),
        ("view-distance", 5),
        ("simulation-distance", 4),
    ]:
        template, count = re.subn(
            "^" + key + "=.*$", f"{key}={value}", template, flags=re.M
        )
        if count != 1:
            raise ValueError(f"Expected one {key} entry in server.properties")
    return template


def prepare(root):
    net = root / "network"
    src = net / "fabric"
    template = (src / "server.properties").read_text(encoding="utf-8")
    for room in range(2, 5):
        target = net / f"fabric{room}"
        if target.exists() or target.is_symlink():
            raise FileExistsError(target)
    for room in range(2, 5):
        target = net / f"fabric{room}"
        props = settings(template, room)
        with tempfile.TemporaryDirectory(dir=net) as tmp:
            stage = Path(tmp) / "room"
            stage.mkdir(mode=0o700)
            (stage / "mx-results").mkdir()
            for name in ["eula.txt", "fabric-server-launch.jar"]:
                shutil.copy2(src / name, stage / name)
            for name in ["mods", "libraries", "versions", ".fabric"]:
                shutil.copytree(src / name, stage / name)
            (stage / "server.properties").write_text(props, encoding="utf-8")
            shutil.copytree(
                src / "config",
                stage / "config",
                ignore=shutil.ignore_patterns("*.db*", "*.sqlite*", "*.log", "*.bak"),
            )
            base = (stage / DATABASE).parent
            shutil.copy2(base / "game-options-default.json", base / "game-options.json")
            seed_schema(src / DATABASE, stage / DATABASE)
            stage.rename(target)
        print("Prepared", target.name)


if __name__ == "__main__":
    os.umask(0o077)
    prepare(Path(__file__).resolve().parents[2])
