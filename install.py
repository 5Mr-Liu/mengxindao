#!/usr/bin/env python3
"""Download, verify and run the Mengxindao Linux installer."""

import hashlib
import os
from pathlib import Path
import platform
import shutil
import subprocess
import sys
from tempfile import TemporaryDirectory
from zipfile import ZipFile, is_zipfile

VERSION = "1.2.1"
ARCHIVE = f"Mengxindao-{VERSION}-linux-x86_64.zip"
URL = f"https://github.com/5Mr-Liu/mengxindao/releases/download/v{VERSION}/{ARCHIVE}"
SHA256 = "f57d712c8101f0bc12a144921449954fe295d63346156384d584f2bc40f71f0d"


def main():
    if (
        sys.platform != "linux"
        or platform.machine() != "x86_64"
        or sys.version_info < (3, 10)
    ):
        sys.exit("Use Linux x86-64 with Python 3.10 or newer.")
    for program in ("curl", "tar"):
        if not shutil.which(program):
            sys.exit(f"Install {program} first.")
    args = sys.argv[1:]
    if not {"--accept-eula", "--verify-only", "--help", "-h"}.intersection(args):
        print("Read the Minecraft EULA at https://aka.ms/MinecraftEULA")
        if not sys.stdin.isatty() or input(
            "Do you accept it for this installation? [y/N] "
        ).strip().lower() not in ("y", "yes"):
            sys.exit("Installation cancelled. No server files were created.")
        args.append("--accept-eula")
    os.umask(0o077)
    with TemporaryDirectory(prefix="mengxindao-") as work:
        archive = Path(work) / ARCHIVE
        if is_zipfile(sys.argv[0]):
            with ZipFile(sys.argv[0]) as installer:
                archive.write_bytes(installer.read(ARCHIVE))
        else:
            print(f"Downloading Mengxindao {VERSION}", flush=True)
            subprocess.run(
                [
                    "curl",
                    "-fsSL",
                    "--proto",
                    "=https",
                    "--proto-redir",
                    "=https",
                    "--retry",
                    "3",
                    "--retry-all-errors",
                    "--connect-timeout",
                    "25",
                    "--max-time",
                    "300",
                    "-o",
                    archive,
                    URL,
                ],
                check=True,
            )
        if hashlib.sha256(archive.read_bytes()).hexdigest() != SHA256:
            sys.exit("Release checksum mismatch. No installer was run.")
        with ZipFile(archive) as package:
            package.extractall(work)
        child = subprocess.Popen(
            [sys.executable, Path(work) / "deploy/install.py", *args]
        )
        while True:
            try:
                return child.wait()
            except KeyboardInterrupt:
                # The controller received the same terminal signal. Let it finish saving.
                continue


if __name__ == "__main__":
    sys.exit(main())
