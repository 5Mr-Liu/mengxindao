#!/usr/bin/env python3
"""Build Mengxindao against an existing Java Edition installation."""

import argparse
import os
import subprocess
import tempfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent
DIST = ROOT / "dist"
PAPER = ("lobby", "bedwars", "bingo", "duels", "skywars", "tnt-run", "arcade", "voice")
FABRIC = {
    "bridge": "Bridge",
    "click": "Click",
    "legacy": "Legacy",
    "menu": "Menu",
    "scope": "ScopeFix",
}


def compile_java(files, classpath, output, release=17):
    output.mkdir(parents=True, exist_ok=True)
    # An argument file avoids command line length limits on Windows.
    args = [
        "-proc:none",
        "-encoding",
        "UTF-8",
        "--release",
        str(release),
        "-d",
        output,
        "-cp",
        os.pathsep.join(map(str, classpath)),
        *sorted(files),
    ]
    argfile = output.parent / "javac.args"
    argfile.write_text(
        "\n".join(
            '"' + str(arg).replace("\\", "/").replace('"', '\\"') + '"' for arg in args
        ),
        encoding="utf-8",
    )
    subprocess.run(["javac", "-J-Dfile.encoding=UTF-8", "@" + str(argfile)], check=True)


def build(module, output, cp, release=17, common=False):
    """Compile modules separately so each plugin gets its own classes and resources."""
    base = ROOT / module
    files = {p.relative_to(base / "src"): p for p in (base / "src").rglob("*.java")}
    if common:
        shared = base.parent / "common/src"
        for p in shared.rglob("*.java"):
            # The lobby records streaks separately and supplies its own Stats.
            files.setdefault(p.relative_to(shared), p)
    with tempfile.TemporaryDirectory() as tmp:
        classes = Path(tmp) / "classes"
        compile_java(files.values(), cp, classes, release)
        tests = list((base / "test").rglob("*Test.java"))
        if tests:
            test_classes = Path(tmp) / "tests"
            compile_java(tests, [classes, *cp], test_classes)
            for test in tests:
                name = ".".join(test.relative_to(base / "test").with_suffix("").parts)
                subprocess.run(
                    [
                        "java",
                        "-ea",
                        "-cp",
                        os.pathsep.join(map(str, [test_classes, classes, *cp])),
                        name,
                    ],
                    check=True,
                )
        jar = DIST / output
        jar.parent.mkdir(parents=True, exist_ok=True)
        with zipfile.ZipFile(jar, "w", zipfile.ZIP_DEFLATED) as z:
            for folder, pattern in [(classes, "*.class"), (base / "res", "*")]:
                for p in sorted(folder.rglob(pattern)):
                    if p.is_file():
                        z.write(p, p.relative_to(folder))
            z.write(ROOT / "LICENSE", "META-INF/LICENSE")
        print(jar.relative_to(ROOT), flush=True)


def server(root):
    plugins = root / "plugins"
    cp = sorted((root / "libraries").rglob("*.jar"))
    for pattern in (
        "AuthMe-*.jar",
        "Parties-*.jar",
        "bedwars-plugin-*.jar",
        "Hungergames-*.jar",
        "IridiumSkyblock-*.jar",
        "PlaceholderAPI-*.jar",
        "Vault.jar",
    ):
        cp.extend(sorted(plugins.glob(pattern)))
    for module in PAPER:
        base = Path("paper") / module
        meta = (ROOT / base / "res/plugin.yml").read_text(encoding="utf-8").splitlines()
        info = dict(
            line.split(": ", 1)
            for line in meta
            if line and line[0].isalpha() and ": " in line
        )
        build(
            base,
            f"paper/{info['name']}-{info['version']}.jar",
            cp,
            common=module != "bedwars",
        )
    with tempfile.TemporaryDirectory() as tmp:
        # Check the standalone compatibility tools without modifying upstream jars.
        compile_java((ROOT / "compat").glob("*.java"), cp, Path(tmp) / "compat")
    network = root / "network"
    build("velocity", "velocity/MengXinGate.jar", [network / "gate/velocity.jar"])
    build(
        "voice-proxy",
        "velocity/MengXinVoice.jar",
        [network / "gate/velocity.jar", network / "gate/plugins/PlasmoVoice.jar"],
    )
    fabric = network / "fabric"
    cp = sorted((fabric / "libraries").rglob("*.jar"))
    cp += sorted((fabric / ".fabric/processedMods").glob("*.jar"))
    cp += sorted((fabric / ".fabric/remappedJars").rglob("server-intermediary.jar"))
    cp.append(fabric / "mods/bingo-2.9.6+mc1.20.1.jar")
    for module, suffix in FABRIC.items():
        build(f"fabric/{module}", f"fabric/MengXinYab{suffix}.jar", cp)


def client(root):
    for folder, version, release in [("v16", "1.16.5", 8), ("v20", "1.20.1", 17)]:
        base = root / folder
        cp = [base / "mapped.jar", *sorted((base / "lib").glob("*.jar"))]
        classpath = base / "cp.txt"
        if classpath.is_file():
            cp.extend(
                base / entry
                for entry in classpath.read_text(encoding="utf-8-sig")
                .strip()
                .split(os.pathsep)
                if entry
            )
        build(
            f"client/{version}",
            f"client/{version}/MengXinBingoUI-{version}.jar",
            cp,
            release,
            common=True,
        )


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("target", choices=["server", "client"])
    parser.add_argument(
        "dependencies", type=Path, help="Dependency directory (see BUILD.md)"
    )
    options = parser.parse_args()
    {"server": server, "client": client}[options.target](options.dependencies.resolve())
