"""Make a clean HMCL-compatible Modrinth pack. No launcher profile is read."""

import hashlib
import json
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

BASE = Path(__file__).resolve().parent
DIST = BASE.parent / "dist/client"
VERSION = "1.2.1"
BINGO = "bingo-2.9.6+mc1.20.1.jar"


def pack(mc, loader, api):
    v16 = mc == "1.16.5"
    deps = json.loads((BASE / "dependencies.json").read_text())
    files = []
    for name in (api, f"plasmovoice-fabric-{mc}-2.1.17.jar", BINGO):
        folder = "config/mengxin-bingo/" if v16 and name == BINGO else "mods/"
        files.append(
            dict(
                path=folder + name,
                env=dict(client="required", server="unsupported"),
                **deps[name],
            )
        )
    manifest = dict(
        formatVersion=1,
        game="minecraft",
        versionId=f"{VERSION}+{mc}",
        name=f"Mengxindao {mc}",
        summary="Fabric client with Bingo UI and Plasmo Voice for Mengxindao.",
        files=files,
        dependencies={"minecraft": mc, "fabric-loader": loader},
    )
    jar = DIST / mc / f"MengXinBingoUI-{mc}.jar"
    out = DIST / f"Mengxindao-{mc}-{VERSION}.mrpack"
    entries = {
        "modrinth.index.json": json.dumps(manifest, indent=2).encode(),
        "overrides/mods/" + jar.name: jar.read_bytes(),
        "overrides/Mengxindao-LICENSE.txt": (BASE.parent / "LICENSE").read_bytes(),
    }
    with ZipFile(out, "w") as z:
        for name, data in entries.items():
            z.writestr(ZipInfo(name), data, compress_type=ZIP_DEFLATED)
    print(hashlib.sha256(out.read_bytes()).hexdigest(), out.name)


if __name__ == "__main__":
    pack("1.16.5", "0.16.0", "fabric-api-0.42.0+1.16.jar")
    pack("1.20.1", "0.16.14", "fabric-api-0.92.2+1.20.1.jar")
