# 萌新岛 · Mengxindao

简体中文 · [English](README.en.md) · [下载发布版](https://github.com/5Mr-Liu/mengxindao/releases/latest)

Minecraft Java 版 1.16.5 和 1.20.1 玩家可在同一大厅组队，参加空岛战争、起床战争、决斗、TNT 跑和饥饿游戏。Bingo 有 4 个房间，支持观战、中途加入和可选的双棋盘界面。

## 一键开服

适用于 Linux x86-64，需要 Python 3.10+、curl 7.71+ 和 tar。建议使用普通用户，在空目录中运行。

下载[单文件安装器](https://github.com/5Mr-Liu/mengxindao/releases/download/v1.1.0/Mengxindao-1.1.0.pyz)，无需解压。将文件放到服务器上，在所在目录执行以下命令。

```sh
python3 Mengxindao-1.1.0.pyz
```

阅读并接受 [Minecraft EULA](https://aka.ms/MinecraftEULA) 后，脚本会下载并校验 Java 17、服务端、插件和模组，导入地图并启动服务。首次安装需要联网，请等到出现 `Mengxindao ready`。

- 默认仅监听 `127.0.0.1:25565`，启用正版验证。需要对外开放时，首次安装用 `python3 Mengxindao-1.1.0.pyz --public`，只开放代理端口。
- 按 Ctrl+C 停服。下次运行 `./mengxindao-server/start.sh`，也可用 `./mengxindao-server/stop.sh` 停服。
- 完整 Bingo 界面需要 Fabric 客户端。安装后，将 `mengxindao-server/clients/` 下对应版本目录里的内容合并到客户端游戏目录。

[部署与构建说明](BUILD.md) · [地图来源](deploy/MAPS.md)

## 许可证

项目代码采用 [GPL-3.0-only](LICENSE)，分发修改版时须按 GPLv3 提供相应源码。NetherGames 地图改编自 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) 资源。其他第三方内容遵循各自的许可证。
