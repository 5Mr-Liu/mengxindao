# Setup and build

Use Java 17 and an existing Minecraft 1.20.1 network. Start with a disposable copy. Keep all backends on loopback and configure Velocity forwarding before allowing players to connect.

## Server components

| Release folder | Install in | Required setup |
| --- | --- | --- |
| `paper/` | `plugins/` | Paper 1.20.1, AuthMe, DeluxeMenus, IridiumSkyblock and BedWars1058 |
| `velocity/` | `network/gate/plugins/` | Velocity, ViaVersion and ViaBackwards |
| `fabric/` | `network/fabric/mods/` | Fabric Loader 0.16.14, Fabric API 0.92.2, Fabric Language Kotlin 1.13.7, FabricProxy-Lite and [Yet Another Minecraft BINGO](https://horrific.dev/bingo/) 2.9.6+mc1.20.1 |

Use the Paper directory as the working directory. Install HungerGames, PlaceholderAPI and Vault for the corresponding lobby features. Merge the DeluxeMenus entries from `examples/plugins/` into your own configuration. Replace map IDs for missing arenas. External maps in the menus refer to [NetherGames assets](https://github.com/NetherGamesMC/assets).

The six sample arenas start disabled. Check their bounds before setting `enabled: true` in `arenas.yml`. An enabled arena restores blocks on startup. The extra SkyWars entries in `examples/optional/` need their own snapshots.

## Bingo rooms

1. Register `lobby` on port 25568 and `bingo`, `bingo2`, `bingo3`, `bingo4` on ports 25569–25572 in Velocity. Route new connections to `lobby`.
2. Initialize the first Fabric room in `network/fabric/`. Bind it to `127.0.0.1`, disable RCON and let Bingo create its database. Stop the room before cloning it.
3. On Linux, copy `network/src/` into the same layout. Run `python3 network/src/prepare_rooms.py` once to create rooms 2–4. It copies private proxy settings locally and starts each database empty. Keep those directories private.
4. Start room 1 normally and run `python3 network/src/room_pool.py` to manage rooms 2–4. Paper and Fabric share the local `mx-results` directories.

## Optional Bingo client

Install Fabric and the matching MengXinBingoUI JAR in the client's `mods/` folder. Obtain the original `bingo-2.9.6+mc1.20.1.jar` separately and keep its filename.

- **1.20.1** — Install Bingo and its Fabric dependencies in `mods/`.
- **1.16.5** — Place the Bingo JAR in `config/mengxin-bingo/` as a resource archive. Keep it out of `mods/`.

## Build from source

Use Python 3.10+ and put JDK 17 on PATH. The build reads local dependencies and writes only project JARs to `dist/`.

```sh
python3 build.py server /path/to/paper
python3 build.py client /path/to/client-dependencies
```

- **Server** — Start Paper and Fabric once to populate their libraries and the Fabric intermediary cache. Keep Velocity at `network/gate/velocity.jar`. The compile classpath uses AuthMe 6.0.1, BedWars1058 23.12.2, HungerGames 1.9.1, IridiumSkyblock 4.1.6, PlaceholderAPI 2.12.3 and Vault. The build checks the standalone tools in `compat/` without changing third-party JARs.
- **Client** — Prepare `v16/` and `v20/` under the dependency directory. Each needs a Fabric intermediary-mapped Minecraft client named `mapped.jar` and its libraries, Fabric Loader, Mixin and ASM in `lib/`. Alternatively, list the libraries in `cp.txt` using the platform classpath separator.

The server build runs the ready and team allocation tests. On Linux, run `python3 network/test_pool.py` and `python3 network/test_prepare.py` to test room management in temporary directories.
