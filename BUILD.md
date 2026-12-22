# Installation

Use a **new** directory on Linux x86-64 with a glibc-based distribution, Python 3.10+, curl 7.71+ and tar. Allow 5 GiB of free disk space for installation and more for worlds. Leave enough available RAM for Paper, Velocity and up to four Fabric processes. The room pool uses Linux memory availability to decide when to prewarm or retire an idle room.

Run [the single-file installer](https://github.com/5Mr-Liu/mengxindao/releases/download/v1.2.1/Mengxindao-1.2.1.pyz) with `python3 Mengxindao-1.2.1.pyz`. The alternative `python3 install.py` command fetches the Linux bundle from GitHub at runtime. For a manually downloaded Linux ZIP, extract it first and use `python3 deploy/install.py --accept-eula` only after reading and agreeing to the EULA. Review the Minecraft EULA when prompted. The installer verifies the Linux bundle and downloads Amazon Corretto 17, Paper 1.20.1, Velocity, Fabric and the [pinned dependencies](deploy/lock.json). The servers and some plugins fetch additional libraries on first launch. Keep Internet access available. No system-wide Java install or root access is needed.

| Option | Effect |
| --- | --- |
| `--directory PATH` | Choose a new or empty server directory. The default is `./mengxindao-server`. |
| `--port 25565` | Select the proxy port. Reserve local ports 25568–25572, or the same offsets from your chosen port. |
| `--public` | Listen on all IPv4 interfaces with Minecraft account authentication. Forward the proxy port for TCP and optional UDP. Keep backend ports private. |
| `--test-offline` | Use an offline proxy on loopback for local testing. Incompatible with `--public`. |
| `--verify-only` | Verify bundled files and check the pinned download list without launching Minecraft. The Python downloader still fetches the Linux ZIP. |
| `--install-only` | Prepare the worlds and databases, then exit before starting the network. |
| `--cache PATH` | Reuse verified downloads outside the server directory. |
| `--accept-eula` | Use only if you agree to the [Minecraft EULA](https://aka.ms/MinecraftEULA). |

The installer runs Paper and Fabric privately to prepare the worlds and four empty Bingo databases. It generates a new forwarding secret. Keep the server directory and logs private. To retry an interrupted install, use the same cache. Existing installations are never overwritten.

## Running the network

Run `./start.sh` in the server directory. Wait for `Mengxindao ready` before connecting. Use `./stop.sh` in a second terminal or press Ctrl+C. Startup logs are under `console/`. For first-time login, follow the AuthMe registration prompt.

The first Bingo room stays up. Rooms 2–4 warm up as memory allows and can also start on demand. To pause background warmup, create an empty `network/pool.pause` file. Remove it to resume.

The installer includes [credited map adaptations](deploy/MAPS.md) and the original arena snapshots. It prepares local compatibility fixes for BedWars1058, IridiumSkyblock, HungerGames and the Bingo spawn tag. Third-party binaries and client artwork are fetched from their upstream distributions.

## Optional Fabric client

Use the matching release pack or install Fabric Loader 0.16.0 for 1.16.5 and 0.16.14 for 1.20.1. Copy the **contents** of `clients/1.16.5/` or `clients/1.20.1/` to the matching game profile, preserving the folders. The 1.16.5 profile reads the [Bingo](https://horrific.dev/bingo/) JAR as a resource in `config/mengxin-bingo/`. Do not move it into `mods/`. The 1.20.1 profile runs the mod directly.

The [voice proxy](https://plasmovoice.com/docs/server/proxy/) relays the standard activation to authorized recipients. Install the proxy plugin and the routing addon together. The installer creates a new forwarding secret shared by the proxy, Paper and the four Bingo backends. Never copy this file to clients. If another proxy port is needed for voice, edit the voice proxy host settings. Backend UDP listeners stay on loopback.

## Manual builds

Use Python 3.10+ and put JDK 17 on PATH. The build reads local dependencies and writes only project JARs to `dist/`.

```sh
python3 build.py server /path/to/paper
python3 build.py client /path/to/client-dependencies
python3 client/pack.py
```

- **Server** — Start Paper and Fabric once to populate their libraries and the Fabric intermediary cache. Keep Velocity at `network/gate/velocity.jar`. The compile classpath uses AuthMe 6.0.1, BedWars1058 23.12.2, HungerGames 1.9.1, IridiumSkyblock 4.1.6, PlaceholderAPI 2.12.3, Parties 3.2.14, Plasmo Voice 2.1.17 (Velocity at `network/gate/plugins/PlasmoVoice.jar`) and Vault. The build checks the standalone tools in `compat/` without changing third-party JARs.
- **Client** — Prepare `v16/` and `v20/` under the dependency directory. Each needs a Fabric intermediary-mapped Minecraft client named `mapped.jar` and its libraries, Fabric Loader, Mixin and ASM in `lib/`. Alternatively, list the libraries in `cp.txt` using the platform classpath separator.

The BedWars compatibility tool defers automatic rejoining until AuthMe login and team restoration. Keep the compatibility tool and the lobby plugin from the same release.

The server build runs the ready and team allocation tests. On Linux, run `python3 network/test_pool.py` and `python3 network/test_prepare.py` to test room management in temporary directories.
