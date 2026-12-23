"""Prepare the pinned FCL tree. Never use the upstream signing configuration."""
import argparse
from hashlib import sha256
import json
from pathlib import Path
import re
import shutil
import subprocess
from urllib.request import urlopen
from zipfile import ZipFile

import local16

HERE = Path(__file__).resolve().parent
UPSTREAM = "https://github.com/FCL-Team/FoldCraftLauncher.git"
TAG = "1.3.5.4"
COMMIT = "aecdab46a51c437103f156d77ea2faf3718874f3"
APP = "io.github.mengxindao.fcl"
RELEASE = "1.2.1"
PACKS = {
    "1.20.1": "ea87296c8520876035a9698d7b24acb70df5fa6dfa515311a0833f7b306e45c0",
    "1.16.5": "bf8b5c2c88ff9e4d79d61704e150ad5eb31a82f9c8d8749bdd27cd1ddfb38c53",
}


def change(text, old, new):
    if text.count(old) != 1:
        raise ValueError(f"Unexpected upstream source at {old!r}")
    return text.replace(old, new)


def patch(path, text):
    if path == "FCL/build.gradle.kts":
        text = text[:text.index("    signingConfigs {")] + text[text.index("    defaultConfig {"):]
        text = re.sub(r"^ +(?:signingConfig =|val pwd =).*\n", "", text, flags=re.M)
        text = change(text, 'applicationId = "com.tungsten.fcl"', f'applicationId = "{APP}"')
        text = change(text, 'versionName = "1.3.5.4"', 'versionName = "1.3.5.4-mxd.1"')
        return text.replace("com.tungsten.fcl.debug.provider", APP + ".debug.provider")
    if path.endswith("AndroidManifest.xml"):
        return change(text, 'android:allowBackup="true"', 'android:allowBackup="false"')
    if path.endswith("values/strings.xml"):
        text = change(text, "com.tungsten.fcl.provider", APP + ".provider")
        return change(text, 'name="app_name" translatable="false">Fold Craft Launcher</string>', 'name="app_name" translatable="false">Mengxindao · FCL</string>')
    if path.endswith("MainActivity.kt"):
        text = change(text, "private fun launchVersion(versionId: String?)",
                      "fun launchVersion(versionId: String?)")
        # Upstream updates cannot replace this separately signed app.
        return change(text, "                UpdateChecker.getInstance().checkAuto(this@MainActivity).start()\n", "")
    if path.endswith("MainUI.java"):
        return change(text, "        checkAnnouncement();",
                      "        new com.tungsten.fcl.mxd.IslandPanel(announcementContainer);")
    if path.endswith("LauncherHelper.kt"):
        return change(text, "                cursorOffset\n            )\n        val launcher =",
                      "                cursorOffset,\n                account is "
                      "com.tungsten.fclcore.auth.offline.OfflineAccount\n            )\n        val launcher =")
    if path.endswith("FCLGameRepository.java"):
        text = change(text, "double scaleFactor, double cursorOffset) {",
                      "double scaleFactor, double cursorOffset, boolean localAccount) {")
        text = change(text, ".setJavaArguments(StringUtils.tokenize(vs.getJavaArgs()))",
                      ".setJavaArguments(com.tungsten.fcl.mxd.IslandPanel.jvmArgs("
                      "FCLApp.getAppContext(), getVersionRoot(version), localAccount, "
                      "StringUtils.tokenize(vs.getJavaArgs())))")
        return change(text, ".setServerIp(vs.getServerIp())",
                      ".setServerIp(com.tungsten.fcl.mxd.IslandPanel.serverFor("
                      "FCLApp.getAppContext(), getVersionRoot(version), vs.getServerIp()))")
    return text.replace('"/FCL', '"/MengxindaoFCL')


def prepare(tree):
    if not tree.exists():
        subprocess.run(["git", "-c", "core.longpaths=true", "clone", "--depth", "1",
                        "--branch", TAG, "--single-branch", UPSTREAM, str(tree)], check=True)

    def git(*args):
        return subprocess.check_output(["git", *args], cwd=tree).decode("utf-8")

    if git("rev-parse", "HEAD").strip() != COMMIT:
        raise ValueError("Use a dedicated checkout of FCL " + TAG)
    main = tree / "FCL/src/main"
    files = ["FCL/build.gradle.kts", "FCL/src/main/AndroidManifest.xml",
             "FCL/src/main/res/values/strings.xml"]
    for filename in ("fcl/game/LauncherHelper.kt", "fcl/activity/MainActivity.kt", "fcl/ui/main/MainUI.java",
                     "fcl/game/FCLGameRepository.java", "fclauncher/utils/FCLPath.java",
                     "fclcore/download/ProcessService.kt", "fcl/game/ModpackHelper.java",
                     "fcl/game/ManuallyCreatedModpackInstallTask.java",
                     "fcl/ui/manage/ModUpdatesPage.java"):
        files.append("FCL/src/main/java/com/tungsten/" + filename)
    for path in files:
        original = git("show", "HEAD:" + path).replace("\r\n", "\n")
        result = patch(path, original)
        if result == original:
            raise ValueError("Patch did not apply to " + path)
        current = (tree / path).read_text(encoding="utf-8")
        if current not in (original, result):
            raise ValueError("Refusing to overwrite local edits to " + path)
        if current != result:
            (tree / path).write_text(result, encoding="utf-8", newline="\n")
    shutil.copytree(HERE / "src", main, dirs_exist_ok=True)
    target = main / "assets/mengxindao"
    target.mkdir(parents=True, exist_ok=True)
    local16.build(tree, target)
    for version, digest in PACKS.items():
        name = f"Mengxindao-{version}-{RELEASE}.mrpack"
        local = HERE.parent / "dist/client" / name
        dest = target / (version + ".mrpack")
        if dest.is_file() and sha256(dest.read_bytes()).hexdigest() == digest:
            continue
        if local.is_file():
            data = local.read_bytes()
        else:
            url = f"https://github.com/5Mr-Liu/mengxindao/releases/download/v{RELEASE}/{name}"
            with urlopen(url, timeout=60) as response:
                data = response.read()
        if sha256(data).hexdigest() != digest:
            raise ValueError("SHA-256 mismatch for " + name)
        dest.write_bytes(data)
        with ZipFile(dest) as z:
            if json.loads(z.read("modrinth.index.json"))["dependencies"]["minecraft"] != version:
                raise ValueError("Minecraft version mismatch")
    print("Ready:", tree)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tree", type=Path, default=HERE.parent / "build/fcl")
    prepare(parser.parse_args().tree.resolve())
