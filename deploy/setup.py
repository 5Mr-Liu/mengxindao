import os, shutil, subprocess, zipfile
from pathlib import Path

BASE = Path(__file__).resolve().parent
APP = BASE.parent


def put(p, s):
    p.parent.mkdir(parents=True, exist_ok=True)
    p.write_text(s.strip() + "\n", encoding="utf-8")


def copy(src, dst):
    dst.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(src, dst)


def javac(root, files):
    cp = [*root.glob("libraries/**/*.jar"), *root.glob("plugins/*.jar")]
    subprocess.run(
        [
            root / "java/bin/javac",
            "-J-XX:ActiveProcessorCount=2",
            "-encoding",
            "UTF-8",
            "-proc:none",
            "--release",
            "17",
            "-cp",
            os.pathsep.join(map(str, cp)),
            "-d",
            root / "classes",
            *files,
        ],
        cwd=root,
        check=True,
    )


def setup_plugins(root):
    plugins = root / "plugins"
    classes = root / "classes"
    cp = [classes, *root.glob("libraries/org/ow2/asm/asm/*/*.jar")]
    for name, tool in [
        ("bedwars-plugin-23.12.2.jar", "BedWarsSidebar"),
        ("IridiumSkyblock-4.1.6.jar", "Paper1201"),
    ]:
        p = plugins / name
        temp = p.with_suffix(".new")
        cmd = [
            root / "java/bin/java",
            "-cp",
            os.pathsep.join(map(str, cp)),
            tool,
            p,
            temp,
        ]
        if tool == "Paper1201":
            cmd.append(classes / "cn/mengxin/compat/IslandCleanup.class")
        subprocess.run(cmd, check=True, cwd=root)
        temp.replace(p)
    name = "me/aymanisam/hungergames/handlers/PacketEventsAdapter.class"
    subprocess.run(
        [
            root / "java/bin/jar",
            "uf",
            plugins / "Hungergames-1.9.1.jar",
            "-C",
            classes,
            name,
        ],
        cwd=root,
        check=True,
    )
    with zipfile.ZipFile(plugins / "SeedWorlds.jar", "w", 8) as z:
        z.writestr(
            "plugin.yml",
            "name: SeedWorlds\nmain: cn.mengxin.setup.SeedWorlds\nversion: 1.0.0\napi-version: '1.20'\n",
        )
        z.write(
            classes / "cn/mengxin/setup/SeedWorlds.class",
            "cn/mengxin/setup/SeedWorlds.class",
        )


def props(root, port):
    put(root / "eula.txt", "eula=true")
    put(
        root / "server.properties",
        f"""server-ip=127.0.0.1
server-port={port}
online-mode=false
enforce-secure-profile=false
enable-rcon=false
enable-query=false
spawn-protection=0
view-distance=5
simulation-distance=4
allow-flight=true
generate-structures=false
max-players=32
level-type=flat
generator-settings={{"biome":"minecraft:the_void","layers":[{{"block":"minecraft:air","height":1}}]}}
motd=Mengxindao
max-tick-time=120000
""",
    )
    put(
        root / "config/paper-world-defaults.yml",
        """spawn:
  keep-spawn-loaded: false
  keep-spawn-loaded-range: 1""",
    )
    put(
        root / "bukkit.yml",
        """settings:
  allow-end: false
  connection-throttle: -1""",
    )


def setup_worlds(root):
    flags = [
        "-Xms128m",
        "-Xmx1232m",
        "-XX:ActiveProcessorCount=3",
        "-Dfile.encoding=UTF-8",
    ]
    java = root / "java/bin/java"
    subprocess.run(
        [java, *flags, "-Dpaperclip.patchonly=true", "-jar", "paper.jar", "nogui"],
        cwd=root,
        check=True,
    )
    javac(
        root,
        [
            BASE / "SeedWorlds.java",
            BASE / "PacketEventsAdapter.java",
            *sorted((APP / "compat").glob("*.java")),
        ],
    )
    setup_plugins(root)
    # Seed with only the import plugin on a stopped, loopback-only instance.
    plugins = root / "plugins"
    staging = root / "staging"
    staging.mkdir()
    for p in plugins.glob("*.jar"):
        if p.name != "SeedWorlds.jar":
            p.rename(staging / p.name)
    put(root / ".installing", "local")
    with (root / "terrain.log").open("wb") as log:
        subprocess.run(
            [java, *flags, "-jar", "paper.jar", "nogui"],
            cwd=root,
            check=True,
            stdout=log,
            stderr=subprocess.STDOUT,
            stdin=subprocess.DEVNULL,
            timeout=360,
        )
    if not (root / ".seeded").exists():
        raise RuntimeError("Map preparation failed. See terrain.log")
    (root / ".installing").unlink()
    (plugins / "SeedWorlds.jar").unlink()
    for p in staging.glob("*.jar"):
        p.rename(plugins / p.name)
    staging.rmdir()
    for cfg in sorted((plugins / "BedWars1058/Arenas").glob("*.yml")):
        w = root / cfg.stem
        target = plugins / "BedWars1058/Cache" / (cfg.stem + ".zip")
        target.parent.mkdir(exist_ok=True)
        regions = sorted(w.glob("region/*.mca"))
        if not regions:
            raise ValueError(f"Missing regions in {w}")
        with zipfile.ZipFile(target, "w", 8) as z:
            for p in [w / "level.dat", *regions]:
                z.write(p, p.relative_to(w))
            z.writestr(
                "paper-world.yml",
                "_version: 30\nspawn:\n  keep-spawn-loaded: false\n  keep-spawn-loaded-range: 1\n",
            )
