# 萌新岛 · Mengxindao

简体中文 · [English](README.en.md) · [下载发布版](https://github.com/5Mr-Liu/mengxindao/releases/latest)

Minecraft Java 版 1.16.5 和 1.20.1 玩家可在同一大厅组队，参加空岛战争、起床战争、决斗、TNT 跑和饥饿游戏。Bingo 有 4 个房间，支持观战、中途加入和可选的双棋盘界面。

另有幸运之柱、色块派对、TNT 传炸弹、密室杀手和建筑大师。用大厅指南针或 `/arcade` 进入，所有人点准备后倒计时 5 秒，`/leave` 返回大厅。

## 安卓手机版

[下载萌新岛 FCL（ARM64）](https://github.com/5Mr-Liu/mengxindao/releases/download/v1.2.1-android.1/Mengxindao-FCL-1.2.1-android.1-arm64-v8a.apk) · [模拟器版与源码](https://github.com/5Mr-Liu/mengxindao/releases/tag/v1.2.1-android.1)

适用于 Android 8 及以上的 Java 版玩家，可与原 FCL 共存。首次打开按提示安装运行环境、添加账户，点首页「设置并进服」，填写服务器地址和端口，选择 1.20.1 或 1.16.5。首次会下载游戏和模组，之后点「一键进服」即可。地址保存在本机，可在「地址与版本」里修改。

定制版支持本地账户，不含微软登录所需的应用 ID。需要微软登录时，可用[官方 FCL](https://github.com/FCL-Team/FoldCraftLauncher/releases) 导入下方整合包。手机麦克风尚未实测。

## 客户端与语音

下载 [1.16.5](https://github.com/5Mr-Liu/mengxindao/releases/download/v1.2.1/Mengxindao-1.16.5-1.2.1.mrpack) · [1.20.1](https://github.com/5Mr-Liu/mengxindao/releases/download/v1.2.1/Mengxindao-1.20.1-1.2.1.mrpack)，用 HMCL 的「安装整合包」导入 `.mrpack`，建议新建独立实例。整合包从 Modrinth 下载 Fabric API、Bingo 和 Plasmo Voice。原版客户端仍可进服游玩。

- 输入 `/yy` 管理语音，按 `V` 设置按键说话或语音激活。使用默认说话键即可，服务器负责分配频道。
- 用 `/party create 队名` 建队，`/party invite 玩家` 邀请，好友用 `/party accept` 加入。大厅与宾果等待室可以跨服通话。
- 对战自动跟随本方，观战单独通话。休闲游戏可手动选择同房频道。点「仅收听」暂停发言，`/yy off` 断开语音。

## 一键开服

适用于 Linux x86-64，需要 Python 3.10+、curl 7.71+ 和 tar。建议使用普通用户，在空目录中运行。

下载[单文件安装器](https://github.com/5Mr-Liu/mengxindao/releases/download/v1.2.1/Mengxindao-1.2.1.pyz)，无需解压。将文件放到服务器上，在所在目录执行以下命令。

```sh
python3 Mengxindao-1.2.1.pyz
```

仅检查安装包可加 `--verify-only`。起床战争掉线后先登录，床还在且重连资格有效时会自动回到原队。

阅读并接受 [Minecraft EULA](https://aka.ms/MinecraftEULA) 后，脚本会下载并校验 Java 17、服务端、插件和模组，导入地图并启动服务。首次安装需要联网，请等到出现 `Mengxindao ready`。

- 默认仅监听 `127.0.0.1:25565`，启用正版验证。需要对外开放时，首次安装用 `python3 Mengxindao-1.2.1.pyz --public`，开放代理的 TCP 游戏端口和同号 UDP 语音端口。
- 按 Ctrl+C 停服。下次运行 `./mengxindao-server/start.sh`，也可用 `./mengxindao-server/stop.sh` 停服。
- 也可以手动安装。将 `mengxindao-server/clients/` 下对应版本目录里的内容合并到客户端游戏目录。

[部署与构建说明](BUILD.md) · [地图来源](deploy/MAPS.md)

## 许可证

项目代码采用 [GPL-3.0-only](LICENSE)，分发修改版时须按 GPLv3 提供相应源码。NetherGames 地图改编自 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) 资源。其他第三方内容遵循各自的许可证。
