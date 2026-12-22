import json, secrets, shutil, zipfile
from setup import APP, BASE, copy, put
import re
import uuid


def voice_settings(root, host, port):
    # One per installation. Use the same settings across all backends.
    token = str(uuid.uuid4())
    server_id = str(uuid.uuid4())
    for path, is_proxy in (
        ("network/gate/plugins/plasmovoice", True),
        ("plugins/PlasmoVoice", False),
        ("network/fabric/config/plasmovoice/server", False),
    ):
        folder = root / path
        ip = host if is_proxy else "127.0.0.1"
        ident = "" if is_proxy else f'server_id = "{server_id}"\n'
        put(
            folder / "config.toml",
            ident + f"""default_language = "zh_cn"
use_crowdin_translations = false
check_for_updates = false
[host]
ip = "{ip}"
port = {port if is_proxy else 0}
""",
        )
        (folder / "forwarding-secret").write_text(token, encoding="ascii")
        (folder / "forwarding-secret").chmod(0o600)


def settings(root, port, online, public):
    gate = root / "network/gate"
    fabric = root / "network/fabric"
    secret = secrets.token_hex(32)
    mode = str(online).lower()
    host = "0.0.0.0" if public else "127.0.0.1"
    if public and not online:
        raise ValueError("Offline tests require loopback")
    put(
        root / "config/paper-global.yml",
        f"""proxies:
  velocity:
    enabled: true
    online-mode: {mode}
    secret: '{secret}'
""",
    )
    put(gate / "forwarding.secret", secret)
    voice_settings(root, host, port)
    put(
        gate / "velocity.toml",
        f"""config-version = "2.7"
bind = "{host}:{port}"
motd = "<gold>Mengxindao</gold> <gray>1.16.5 / 1.20.1</gray>"
show-max-players = 32
online-mode = {mode}
force-key-authentication = false
player-info-forwarding-mode = "modern"
forwarding-secret-file = "forwarding.secret"
announce-forge = false
ping-passthrough = "DESCRIPTION"
[servers]
lobby = "127.0.0.1:{port+3}"
bingo = "127.0.0.1:{port+4}"
bingo2 = "127.0.0.1:{port+5}"
bingo3 = "127.0.0.1:{port+6}"
bingo4 = "127.0.0.1:{port+7}"
try = ["lobby"]
[forced-hosts]
[advanced]
login-ratelimit = 1000
connection-timeout = 10000
read-timeout = 60000
""",
    )
    put(
        fabric / "config/FabricProxy-Lite.toml",
        f"""hackOnlineMode = false
hackEarlySend = true
hackMessageChain = true
secret = "{secret}" """,
    )
    put(fabric / "eula.txt", "eula=true")
    put(
        fabric / "server.properties",
        f"""server-ip=127.0.0.1
server-port={port+4}
online-mode=false
enforce-secure-profile=false
enable-rcon=false
enable-query=false
spawn-protection=0
level-name=yab_game
view-distance=5
simulation-distance=4
difficulty=normal
max-players=8
max-tick-time=120000
initial-enabled-packs=vanilla,fabric
""",
    )
    put(
        root / "network/ports.json",
        json.dumps(dict(host=host, port=port, online=online)),
    )
    for n in ["ViaVersion", "ViaBackwards"]:
        jar = next((root / "plugins").glob(n + "-*.jar"))
        copy(jar, gate / "plugins" / jar.name)
    put(
        root / "plugins/PlaceholderAPI/config.yml",
        "cloud_enabled: false\ndetect_malicious_expansions: true",
    )
    put(
        root / "plugins/AuthMe/config.yml",
        """settings:
  messagesLanguage: zhcn
  perPlayerLocale: false
  useAsyncTasks: false
  useWelcomeMessage: false
  sessions:
    enabled: false
  restrictions:
    maxRegPerIp: 4
    displayOtherAccounts: false
    teleportUnAuthedToSpawn: false
    allowMovement: false
  registration:
    enabled: true
    force: true
Protection:
  geoIpDatabase:
    enabled: false
""",
    )
    put(
        root / "plugins/HungerGames/settings.yml",
        """lobby-world: world
legacy-world-structure: true
tips: false
whitelist-worlds: false
ignored-worlds:
- world_nether
- world_the_end
reset-world: false
spectating: true
custom-teams: false
default-language: zh_cn
database:
  enabled: false
""",
    )
    put(
        root / "permissions.yml",
        """mengxindao.players:
  default: true
  children:
    hungergames.join: true
    hungergames.vote: true
    hungergames.leave: true
    hungergames.spectate: true
    bedwars.join: true
    bedwars.leave: true
    bedwars.party: true
    parties.user.create: true
    parties.user.invite: true
    parties.user.accept: true
    parties.user.join: true
    parties.user.deny: true
    parties.user.info: true
    parties.user.leave: true
    parties.user.kick: true
    parties.user.help: true
    parties.user.sendmessage: true
    parties.user.chat: true
    iridiumskyblock.island: true
    iridiumskyblock.create: true
    iridiumskyblock.home: true
    iridiumskyblock.visit: true
    iridiumskyblock.teleport: true
""",
    )
    # Keep the upstream loot table and add the custom map settings on top.
    hg = root / "plugins/HungerGames/hg1"
    with zipfile.ZipFile(root / "plugins/Hungergames-1.9.1.jar") as jar:
        (hg / "items.yml").write_bytes(jar.read("items.yml"))
        defaults = jar.read("config.yml").decode("utf-8-sig")
    overrides = (hg / "config.yml").read_text()
    for section in re.findall(r"(?m)^[a-z-]+:", overrides):
        defaults = re.sub(
            r"(?m)^" + section + r"[^\n]*\n(?:(?:[ \t]+[^\n]*|-[^\n]*)\n)*",
            "",
            defaults,
        )
    put(hg / "config.yml", defaults.rstrip() + "\n" + overrides)
    for source, folder in [
        ("paper", root / "plugins"),
        ("velocity", gate / "plugins"),
        ("fabric", fabric / "mods"),
    ]:
        for p in (APP / "dist" / source).glob("*.jar"):
            copy(p, folder / p.name)
    shutil.copytree(APP / "examples/plugins", root / "plugins", dirs_exist_ok=True)
    sw = root / "plugins/MengXinSkyWars/arenas.yml"
    put(sw, sw.read_text() + (APP / "examples/optional/skywars.yml").read_text())
    for p in (root / "plugins").glob("MengXin*/arenas.yml"):
        put(p, p.read_text().replace("enabled: false", "enabled: true"))
    for p in (APP / "network/src").glob("*.py"):
        copy(p, root / "network/src" / p.name)
    copy(BASE / "run.py", root / "run.py")
    for name, cmd in [("start", ""), ("stop", "--stop")]:
        p = root / (name + ".sh")
        put(p, '#!/bin/sh\ncd "$(dirname "$0")" || exit 1\nexec python3 run.py ' + cmd)
        p.chmod(0o700)


def resources(root, lang):
    fabric = root / "network/fabric"
    copy(root / "cache/mojang_1.20.1.jar", fabric / ".fabric/server/1.20.1-server.jar")
    bingo = next((fabric / "mods").glob("bingo-*.jar"))
    ns = "yet-another-minecraft-bingo"
    with zipfile.ZipFile(bingo) as z:
        table = {
            "mc": json.loads(lang.read_bytes()),
            "yab": json.loads(z.read("assets/" + ns + "/lang/zh_cn.json")),
        }
        tag = z.read("data/" + ns + "/tags/block/invalid_spawn.json")
    with zipfile.ZipFile(fabric / "mods/yab-1.20.1-spawn-data.jar", "w", 8) as z:
        z.writestr(
            "fabric.mod.json",
            json.dumps(
                dict(
                    schemaVersion=1,
                    id="yab_spawn_data_fix",
                    name="YAB 1.20.1 Spawn Tag",
                    version="1.0.0",
                    environment="*",
                    depends={"minecraft": "1.20.1", ns: "2.9.6+mc1.20.1"},
                )
            ),
        )
        z.writestr("data/" + ns + "/tags/blocks/invalid_spawn.json", tag)
    labels = re.sub(
        r"\{(mc|yab):([^}]+)\}",
        lambda m: table[m[1]][m[2]],
        (BASE / "labels.tsv").read_text(),
    )
    put(fabric / "config/mengxin-yab/task-labels.tsv", labels)
    for version in ("1.16.5", "1.20.1"):
        base = root / "clients" / version
        mod = next((APP / "dist/client" / version).glob("*.jar"))
        copy(mod, base / "mods" / mod.name)
        if version == "1.20.1":
            api = next((fabric / "mods").glob("fabric-api*.jar"))
            copy(api, base / "mods" / api.name)
            copy(
                fabric / "mods/PlasmoVoice.jar",
                base / "mods/plasmovoice-fabric-1.20.1-2.1.17.jar",
            )
            copy(bingo, base / "mods" / bingo.name)
        else:
            copy(bingo, base / "config/mengxin-bingo" / bingo.name)
