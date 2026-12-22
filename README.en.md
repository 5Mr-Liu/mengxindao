# Mengxindao

[简体中文](README.md) · English · [Latest release](https://github.com/5Mr-Liu/mengxindao/releases/latest)

Minecraft Java Edition 1.16.5 and 1.20.1 players share a lobby, SkyWars, BedWars, Duels, TNT Run and Hunger Games. Four Bingo rooms support spectators, optional mid-game entry and an optional two-board client UI. The in-game menus are in Chinese.

Other games include Lucky Pillars, Color Party, TNT Tag, Murder Mystery and Build Battle. Use the lobby compass or `/arcade`. All players must ready up before the five-second countdown. Use `/leave` to return.

## Client and voice

Download [1.16.5](https://github.com/5Mr-Liu/mengxindao/releases/download/v1.2.1/Mengxindao-1.16.5-1.2.1.mrpack) · [1.20.1](https://github.com/5Mr-Liu/mengxindao/releases/download/v1.2.1/Mengxindao-1.20.1-1.2.1.mrpack) and import the `.mrpack` into a fresh HMCL instance. Fabric API, Bingo and Plasmo Voice download from Modrinth. Vanilla clients can still play without voice.

- Open `/yy` for channel controls. Press `V` to configure push-to-talk or voice activation on the default activation.
- Use `/party create NAME`, `/party invite PLAYER` and `/party accept`. Friends can talk across the hub and Bingo waiting rooms.
- Teams and spectators have separate channels during competitive play. Casual rooms offer opt-in chat. Use `/yy listen` to toggle listening only or `/yy off` to disconnect.

## Quick start

Use Linux x86-64 with Python 3.10+, curl 7.71+ and tar. Run as a regular user in a new directory.

Download the [single-file installer](https://github.com/5Mr-Liu/mengxindao/releases/download/v1.2.1/Mengxindao-1.2.1.pyz), transfer it to the server and run it without extracting it.

```sh
python3 Mengxindao-1.2.1.pyz
```

Add `--verify-only` to check the package without installing. After a disconnect, log in to rejoin your BedWars team if your bed and reconnect slot are still available.

After you review and accept the [Minecraft EULA](https://aka.ms/MinecraftEULA), the installer downloads and verifies Java 17, the servers, plugins and mods. It imports the arenas and starts the network. Wait for `Mengxindao ready`.

- The default is an authenticated proxy on `127.0.0.1:25565`. To allow remote players, run `python3 Mengxindao-1.2.1.pyz --public` on the first install and expose the proxy port for TCP gameplay and optional UDP voice.
- Press Ctrl+C to stop. Use `./mengxindao-server/start.sh` to restart or `./mengxindao-server/stop.sh` to stop from another terminal.
- For the full Bingo UI, install Fabric and merge the contents of the matching folder under `mengxindao-server/clients/` into your game directory.

[Setup and build](BUILD.md) · [Map credits](deploy/MAPS.md)

## License

The code is [GPL-3.0-only](LICENSE). Distribute corresponding source under GPLv3 with modified versions. The NetherGames adaptations use [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Other third-party components retain their own licenses.
