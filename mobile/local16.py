"""Build the FCL-only Fabric adapter for Minecraft 1.16.5 local profiles."""
from hashlib import sha256
import os
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
from urllib.request import urlopen
from zipfile import ZipFile, ZipInfo

DEPS = {
    "https://libraries.minecraft.net/com/mojang/authlib/2.1.28/authlib-2.1.28.jar":
        "bae2283ec6afde9806142cd877b786123143ae50686fdd138ddb281b3de81d59",
    "https://maven.fabricmc.net/net/fabricmc/sponge-mixin/0.15.0+mixin.0.8.7/sponge-mixin-0.15.0+mixin.0.8.7.jar":
        "265ffe8b5b3a6b7e0c93749fe431bbb58523b429663caf1bc722d4ed72856702",
}


def build(tree, target):
    source = Path(__file__).resolve().parent / "local16"
    libs = tree / "build/mxd-compile"
    libs.mkdir(exist_ok=True, parents=True)
    for url, checksum in DEPS.items():
        file = libs / url.split("/")[-1]
        if not file.exists():
            with urlopen(url, timeout=90) as response:
                file.write_bytes(response.read())
        if sha256(file.read_bytes()).hexdigest() != checksum:
            raise ValueError("Invalid compile dependency " + file.name)
    with TemporaryDirectory() as temp:
        javac = str(Path(os.environ["JAVA_HOME"]) / "bin/javac") if "JAVA_HOME" in os.environ else "javac"
        subprocess.run([javac, "--release", "8", "-proc:none", "-encoding", "UTF-8",
                        "-cp", str(libs / "*"), "-d", temp, str(source / "LocalProfile.java")],
                       check=True)
        with ZipFile(target / "local16.jar", "w") as out:
            for name in ("fabric.mod.json", "mxd-local16.mixins.json"):
                out.writestr(ZipInfo(name), (source / name).read_bytes())
            for file in sorted(Path(temp).rglob("*.class")):
                out.writestr(ZipInfo(file.relative_to(temp).as_posix()), file.read_bytes())
