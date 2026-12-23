"""Check packaged dependencies and ABI selection without starting an emulator."""
from hashlib import sha256
from io import BytesIO
from pathlib import Path
import sys
from zipfile import ZipFile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from prepare import PACKS


def check(path):
    with ZipFile(path) as apk:
        assert apk.testzip() is None
        names = apk.namelist()
        assert not any(n.endswith((".jks", ".p12", ".pepk", ".keystore", ".pem")) for n in names)
        assert not any(n.endswith(("servers.dat", "accounts.json")) for n in names)
        # The upstream file sets mobile graphics defaults. It must not contain a saved server.
        assert b"server" not in apk.read("assets/options.txt").lower()
        for version, digest in PACKS.items():
            assert sha256(apk.read("assets/mengxindao/" + version + ".mrpack")).hexdigest() == digest
        with ZipFile(BytesIO(apk.read("assets/mengxindao/local16.jar"))) as adapter:
            assert set(adapter.namelist()) == {
                "io/github/mengxindao/local16/LocalProfile.class",
                "fabric.mod.json", "mxd-local16.mixins.json",
            }
        abis = {name.split("/")[1] for name in names if name.startswith("lib/") and name.endswith(".so")}
        assert len(abis) == 1
        abi = abis.pop()
        arch = {"arm64-v8a": "arm64", "x86_64": "x86_64"}[abi]
        for runtime in ("jre8", "jre17"):
            assert f"assets/app_runtime/java/{runtime}/bin-{arch}.tar.xz" in names
        print(path, abi, "OK")


if __name__ == "__main__":
    if not sys.argv[1:]:
        raise SystemExit("Usage: check_apk.py APK [APK ...]")
    for arg in sys.argv[1:]:
        check(arg)
